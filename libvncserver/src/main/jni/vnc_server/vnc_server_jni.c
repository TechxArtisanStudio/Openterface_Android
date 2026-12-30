/*
 * JNI bridge for VNC Server (libvncserver)
 *
 * Exposes libvncserver functionality to Java:
 * - Server lifecycle (start/stop)
 * - Frame pushing (raw RGBX frames from UVC camera)
 * - Input event callbacks (mouse/keyboard from VNC clients)
 */

#include <jni.h>
#include <android/log.h>
#include <pthread.h>
#include <string.h>
#include <time.h>

#if defined(__aarch64__)
#include <arm_neon.h>
#define VNC_USE_NEON 1
#endif
#include <rfb/rfb.h>
#include <rfb/rfbconfig.h>

#define TAG "VncServerJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, TAG, __VA_ARGS__)

/* Frame buffer format: 32-bit RGBA/RGBX (R at lowest address) */
#define BPP 4

/* Dirty-tile frame differencing. The capture side compares each incoming NV12
 * frame against the previous one in 32x32 pixel tiles, converts only the
 * changed tiles into the libvncserver framebuffer and queues their rectangles
 * for the server thread to mark as modified. Full-frame updates (and the
 * resulting multi-megabyte encode on every frame) are only used when most of
 * the screen changed, or on the very first frame. */
#define VNC_TILE 32
#define VNC_DIRTY_MAX 512

typedef struct {
    int x0, y0, x1, y1;
} vnc_dirty_rect_t;

/* libyuv (vnc_libyuv static library, C linkage from libyuv.h).
 * Converts NV12 straight into the VNC framebuffer (same output layout as the
 * previous libyuv::J420ToABGR call used for PIXEL_FORMAT_RGBX). */
extern int NV12ToABGR(const unsigned char *src_y, int src_stride_y,
                      const unsigned char *src_uv, int src_stride_uv,
                      unsigned char *dst_abgr, int dst_stride_abgr,
                      int width, int height);

/* Native handle structure */
typedef struct {
    rfbScreenInfoPtr screen;
    pthread_t server_thread;
    volatile int running;
    volatile int client_connected;
    JavaVM *jvm;
    jobject java_callbacks;
    char password[9];
    int width;
    int height;
    int port;
    int preferred_encoding;  /* -1 = auto (client decides), else RFB encoding constant */
    int quality_level;       /* -1 = client decides, 0-100 JPEG quality */
    int compress_level;      /* -1 = client decides, 0-9 zlib compression */

    /* Dirty-tile frame differencing state.
     * prev_nv12 / tile_flags / prev_valid are only touched by the capture
     * thread inside vncServerPushNv12(). The dirty rect queue is shared with
     * the server thread and protected by dirty_mutex. */
    int stride;              /* 16-byte aligned NV12 plane stride */
    int uv_height;
    unsigned char *prev_nv12;
    unsigned char *tile_flags;   /* cols * rows bytes */
    int prev_valid;
    pthread_mutex_t dirty_mutex;
    vnc_dirty_rect_t dirty_rects[VNC_DIRTY_MAX];
    int dirty_count;
    int dirty_full;

    /* Capture-thread push diagnostics (logged every ~3 s while a client is connected) */
    long long stat_last_ms;
    int stat_frames;
    int stat_dirty_tiles;
    int stat_full;
    int stat_nochange;
    double stat_work_us;
    long long stat_cpu_us;
    long long last_dirty_log_ms;
    long long last_drain_log_ms;
    long long last_proc_log_ms;
} vnc_server_t;

static long long now_us(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long long)ts.tv_sec * 1000000LL + ts.tv_nsec / 1000;
}

static long long now_thread_cpu_us(void) {
    struct timespec ts;
    clock_gettime(CLOCK_THREAD_CPUTIME_ID, &ts);
    return (long long)ts.tv_sec * 1000000LL + ts.tv_nsec / 1000;
}

/* Forward declarations */
static void *vnc_server_thread(void *arg);
static void ptr_input(int buttonMask, int x, int y, rfbClientPtr cl);
static void kbd_input(rfbBool down, rfbKeySym keySym, rfbClientPtr cl);
static enum rfbNewClientAction client_connected(rfbClientPtr cl);
static void client_gone(rfbClientPtr cl);

/* JNI global references */
static jmethodID mid_on_client_connected;
static jmethodID mid_on_client_disconnected;
static jmethodID mid_on_pointer_event;
static jmethodID mid_on_keyboard_event;

/* Obtain a JNIEnv for the current native thread.
 * Sets *need_detach to 1 only if this call attached a previously detached
 * thread. Callbacks can fire on the Java main thread (e.g. client_gone from
 * vncServerStop -> rfbShutdownServer); detaching that thread would abort the
 * runtime ("attempting to detach while still running code"). */
static JNIEnv *get_jni_env(vnc_server_t *server, int *need_detach) {
    JNIEnv *env = NULL;
    *need_detach = 0;
    jint rc = (*server->jvm)->GetEnv(server->jvm, (void **)&env, JNI_VERSION_1_6);
    if (rc == JNI_OK) return env;
    if (rc == JNI_EDETACHED) {
        if ((*server->jvm)->AttachCurrentThread(server->jvm, (void **)&env, NULL) == JNI_OK) {
            *need_detach = 1;
            return env;
        }
    }
    return NULL;
}

static void release_jni_env(vnc_server_t *server, int need_detach) {
    if (need_detach) {
        (*server->jvm)->DetachCurrentThread(server->jvm);
    }
}

/* Client gone hook - per-client data */
typedef struct {
    vnc_server_t *server;
    char client_host[256];
    int has_reported_encoding;
} client_data_t;

/* ============================================================
 * JNI_OnLoad - Register native methods and cache method IDs
 * ============================================================ */
JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    JNIEnv *env;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }
    LOGI("VNC Server JNI loaded");
    return JNI_VERSION_1_6;
}

/* ============================================================
 * vncServerStart - Start the VNC server
 * Returns native handle as jlong (0 on failure)
 * ============================================================ */
JNIEXPORT jlong JNICALL Java_com_openterface_AOS_vnc_VncServerNative_vncServerStart(
    JNIEnv *env, jclass clazz, jstring j_password, jint j_port, jint j_width, jint j_height,
    jint j_encoding, jint j_quality, jint j_compress)
{
    vnc_server_t *server = calloc(1, sizeof(vnc_server_t));
    if (!server) {
        LOGE("Failed to allocate server structure");
        return 0;
    }

    /* Copy password */
    if (j_password) {
        const char *pass = (*env)->GetStringUTFChars(env, j_password, NULL);
        strncpy(server->password, pass, sizeof(server->password) - 1);
        server->password[sizeof(server->password) - 1] = '\0';
        (*env)->ReleaseStringUTFChars(env, j_password, pass);
    }

    server->width = j_width;
    server->height = j_height;
    server->port = j_port;
    server->preferred_encoding = j_encoding;
    server->quality_level = j_quality;
    server->compress_level = j_compress;

    /* Clamp compress level to valid Tight encoding range */
    if (server->compress_level > 3) server->compress_level = 3;
    server->running = 1;
    server->client_connected = 0;

    /* Set server-level forced encoding (-1 = auto, >= 0 = forced) */
    /* Will be applied to screen after rfbGetScreen returns */

    /* Save Java VM for callbacks from other threads */
    (*env)->GetJavaVM(env, &server->jvm);
    server->java_callbacks = NULL;

    /* Dirty-tile frame differencing buffers */
    server->stride = (j_width + 15) & ~15;
    server->uv_height = (j_height + 1) / 2;
    {
        size_t prev_size = (size_t)server->stride * j_height +
                           (size_t)server->stride * server->uv_height;
        int cols = (j_width + VNC_TILE - 1) / VNC_TILE;
        int rows = (j_height + VNC_TILE - 1) / VNC_TILE;
        server->prev_nv12 = (unsigned char *)calloc(1, prev_size);
        server->tile_flags = (unsigned char *)calloc((size_t)cols * rows, 1);
        if (!server->prev_nv12 || !server->tile_flags) {
            LOGE("Failed to allocate frame differencing buffers");
            free(server->prev_nv12);
            free(server->tile_flags);
            free(server);
            return 0;
        }
        server->prev_valid = 0;
        pthread_mutex_init(&server->dirty_mutex, NULL);
    }

    /* Create libvncserver screen */
    server->screen = rfbGetScreen(NULL, NULL, j_width, j_height, 8, 3, BPP);
    if (!server->screen) {
        LOGE("Failed to create VNC screen");
        free(server->prev_nv12);
        free(server->tile_flags);
        free(server);
        return 0;
    }

    /* Send pending updates right away (default is a 5 ms deferral). */
    server->screen->deferUpdateTime = 0;

    /* Set screenData so callbacks can find our server struct */
    server->screen->screenData = server;

    server->screen->frameBuffer = (char *)malloc(j_width * j_height * BPP);
    if (!server->screen->frameBuffer) {
        LOGE("Failed to allocate framebuffer");
        free(server->prev_nv12);
        free(server->tile_flags);
        rfbScreenCleanup(server->screen);
        free(server);
        return 0;
    }
    memset(server->screen->frameBuffer, 0, j_width * j_height * BPP);

    /* Configure server callbacks */
    server->screen->ptrAddEvent = ptr_input;
    server->screen->kbdAddEvent = kbd_input;
    server->screen->newClientHook = client_connected;

    server->screen->port = j_port;

    /* Set VNC password if provided */
    if (server->password[0] != '\0') {
        char **passwds = malloc(sizeof(char*) * 2);
        if (passwds) {
            passwds[0] = strdup(server->password);
            passwds[1] = NULL;
            server->screen->authPasswdData = (void*)passwds;
            server->screen->passwordCheck = rfbCheckPasswordByList;
        }
    }

    /* Note: Encoding, quality and compression settings are per-client in this version of libvncserver */
    /* They will be set to defaults when clients connect */


    LOGI("Starting VNC server on port %d, %dx%d", j_port, j_width, j_height);

    /* Start server thread */
    if (pthread_create(&server->server_thread, NULL, vnc_server_thread, server) != 0) {
        LOGE("Failed to create server thread");
        pthread_mutex_destroy(&server->dirty_mutex);
        free(server->prev_nv12);
        free(server->tile_flags);
        free(server->screen->frameBuffer);
        rfbScreenCleanup(server->screen);
        free(server);
        return 0;
    }

    return (jlong)server;
}

/* ============================================================
 * vncServerStop
 * ============================================================ */
JNIEXPORT void JNICALL Java_com_openterface_AOS_vnc_VncServerNative_vncServerStop(
    JNIEnv *env, jclass clazz, jlong j_handle)
{
    vnc_server_t *server = (vnc_server_t *)j_handle;
    if (!server) return;

    server->running = 0;

    pthread_join(server->server_thread, NULL);

    /* The event loop only stops calling rfbProcessEvents(); it does not close the
     * listening sockets. Without an explicit shutdown the port stays in LISTEN with
     * no thread accepting connections, so the next start can never be reached. */
    if (server->screen) {
        rfbShutdownServer(server->screen, TRUE);
        LOGI("VNC server sockets closed");
        if (server->screen->frameBuffer) {
            free(server->screen->frameBuffer);
        }
        rfbScreenCleanup(server->screen);
    }

    if (server->java_callbacks) {
        JNIEnv *cb_env;
        if ((*server->jvm)->GetEnv(server->jvm, (void **)&cb_env, JNI_VERSION_1_6) == JNI_OK) {
            (*cb_env)->DeleteGlobalRef(cb_env, server->java_callbacks);
        }
    }

    pthread_mutex_destroy(&server->dirty_mutex);
    free(server->prev_nv12);
    free(server->tile_flags);

    LOGI("VNC server stopped");
    free(server);
}

/* ============================================================
 * Dirty-rect queue helpers (capture thread produces, server thread drains)
 * ============================================================ */

static void enqueue_full_locked(vnc_server_t *server) {
    server->dirty_full = 1;
    server->dirty_count = 0;
}

static void enqueue_rect_locked(vnc_server_t *server, int x0, int y0, int x1, int y1) {
    if (server->dirty_full) return;
    if (x0 < 0) x0 = 0;
    if (y0 < 0) y0 = 0;
    if (x1 > server->width) x1 = server->width;
    if (y1 > server->height) y1 = server->height;
    if (x1 <= x0 || y1 <= y0) return;
    if (server->dirty_count >= VNC_DIRTY_MAX) {
        enqueue_full_locked(server);
        return;
    }
    vnc_dirty_rect_t *r = &server->dirty_rects[server->dirty_count++];
    r->x0 = x0;
    r->y0 = y0;
    r->x1 = x1;
    r->y1 = y1;
}

static void drain_dirty_rects(vnc_server_t *server) {
    vnc_dirty_rect_t local[VNC_DIRTY_MAX];
    int n = 0;
    int full = 0;

    pthread_mutex_lock(&server->dirty_mutex);
    if (server->dirty_full) {
        full = 1;
        server->dirty_full = 0;
        server->dirty_count = 0;
    } else if (server->dirty_count > 0) {
        n = server->dirty_count;
        memcpy(local, server->dirty_rects, (size_t)n * sizeof(local[0]));
        server->dirty_count = 0;
    }
    pthread_mutex_unlock(&server->dirty_mutex);

    if (full) {
        rfbMarkRectAsModified(server->screen, 0, 0, server->width, server->height);
    } else {
        for (int i = 0; i < n; i++) {
            rfbMarkRectAsModified(server->screen, local[i].x0, local[i].y0,
                                  local[i].x1, local[i].y1);
        }
    }
    if (n > 0 || full) {
        long long tms = now_us() / 1000;
        if (tms - server->last_drain_log_ms >= 100) {
            server->last_drain_log_ms = tms;
            LOGI("drain mark: t=%lld n=%d full=%d", tms, n, full);
        }
    }
}

/* Scan the incoming NV12 frame against the previous one in row-major order
 * (sequential streaming, hardware prefetch friendly) and fill tile_flags
 * (cols*rows bytes) with 1 for every 32x32 tile that changed, 0 otherwise.
 *
 * Sampling: every other luma row at full column resolution (thin features
 * like a 1 px caret are still caught across several sampled rows) and every
 * other chroma row. Vector chunks are 16 bytes; any chunk whose max abs
 * difference exceeds the threshold bumps the tile's hit counter. A tile is
 * dirty when it collected at least 2 hits, which rejects isolated MJPEG
 * noise spikes. Returns the number of dirty tiles. */
static int scan_dirty_tiles(const unsigned char *cur_y, const unsigned char *prev_y,
                            const unsigned char *cur_uv, const unsigned char *prev_uv,
                            int stride, int w, int h, int cols, int rows,
                            unsigned char *flags) {
    const int ntiles = cols * rows;
    memset(flags, 0, (size_t)ntiles);

#ifdef VNC_USE_NEON
    /* Luma plane: 16 px per NEON op. Tile column is (xx >> 5); tile row is
     * (yy >> 5) because VNC_TILE == 32. */
    for (int yy = 0; yy < h; yy += 2) {
        const unsigned char *a = cur_y + (size_t)yy * stride;
        const unsigned char *b = prev_y + (size_t)yy * stride;
        unsigned char *rf = flags + (size_t)(yy >> 5) * cols;
        int xx = 0;
        for (; xx + 16 <= w; xx += 16) {
            uint8x16_t d = vabdq_u8(vld1q_u8(a + xx), vld1q_u8(b + xx));
            if (vmaxvq_u8(d) > 10) {
                unsigned char *p = &rf[xx >> 5];
                if (*p < 255) (*p)++;
            }
        }
        for (; xx < w; xx += 2) {
            int d = a[xx] - b[xx];
            if (d > 10 || d < -10) {
                unsigned char *p = &rf[xx >> 5];
                if (*p < 255) (*p)++;
            }
        }
    }
    /* Chroma plane: interleaved U,V bytes. Chroma row yy maps to luma row
     * 2*yy, so its tile row is (yy >> 4). */
    const int ch = (h + 1) / 2;
    for (int yy = 0; yy < ch; yy += 2) {
        const unsigned char *a = cur_uv + (size_t)yy * stride;
        const unsigned char *b = prev_uv + (size_t)yy * stride;
        unsigned char *rf = flags + (size_t)(yy >> 4) * cols;
        int xx = 0;
        for (; xx + 16 <= w; xx += 16) {
            uint8x16_t d = vabdq_u8(vld1q_u8(a + xx), vld1q_u8(b + xx));
            if (vmaxvq_u8(d) > 24) {
                unsigned char *p = &rf[xx >> 5];
                if (*p < 255) (*p)++;
            }
        }
        for (; xx + 1 < w; xx += 2) {
            int du = a[xx] - b[xx];
            int dv = a[xx + 1] - b[xx + 1];
            if (du > 24 || du < -24 || dv > 24 || dv < -24) {
                unsigned char *p = &rf[xx >> 5];
                if (*p < 255) (*p)++;
            }
        }
    }
#else
    for (int yy = 0; yy < h; yy += 2) {
        const unsigned char *a = cur_y + (size_t)yy * stride;
        const unsigned char *b = prev_y + (size_t)yy * stride;
        unsigned char *rf = flags + (size_t)(yy >> 5) * cols;
        for (int xx = 0; xx < w; xx++) {
            int d = a[xx] - b[xx];
            if (d > 10 || d < -10) {
                unsigned char *p = &rf[xx >> 5];
                if (*p < 255) (*p)++;
            }
        }
    }
    const int ch = (h + 1) / 2;
    for (int yy = 0; yy < ch; yy += 2) {
        const unsigned char *a = cur_uv + (size_t)yy * stride;
        const unsigned char *b = prev_uv + (size_t)yy * stride;
        unsigned char *rf = flags + (size_t)(yy >> 4) * cols;
        for (int xx = 0; xx + 1 < w; xx += 2) {
            int du = a[xx] - b[xx];
            int dv = a[xx + 1] - b[xx + 1];
            if (du > 24 || du < -24 || dv > 24 || dv < -24) {
                unsigned char *p = &rf[xx >> 5];
                if (*p < 255) (*p)++;
            }
        }
    }
#endif

    int dirty = 0;
    for (int i = 0; i < ntiles; i++) {
        unsigned char v = (flags[i] >= 2) ? 1u : 0u;
        flags[i] = v;
        dirty += v;
    }
    return dirty;
}

static void record_push_stats(vnc_server_t *server, long long t_start, long long t_start_cpu,
                              int dirty_tiles, int full, int nochange) {
    if (!server->client_connected) return;
    long long now = now_us();
    if (server->stat_last_ms == 0) server->stat_last_ms = now / 1000;
    server->stat_frames++;
    server->stat_dirty_tiles += dirty_tiles;
    server->stat_full += full;
    server->stat_nochange += nochange;
    server->stat_work_us += (double)(now - t_start);
    server->stat_cpu_us += (now_thread_cpu_us() - t_start_cpu);
    long long now_ms = now / 1000;
    if (now_ms - server->stat_last_ms >= 3000) {
        int n = server->stat_frames > 0 ? server->stat_frames : 1;
        LOGI("push stats: %d frames/%lldms, nochange=%d full=%d avgDirtyTiles=%.1f avgWork=%.2fms avgCpu=%.2fms",
             server->stat_frames, now_ms - server->stat_last_ms,
             server->stat_nochange, server->stat_full,
             (double)server->stat_dirty_tiles / n, server->stat_work_us / (n * 1000.0),
             (double)server->stat_cpu_us / (n * 1000.0));
        server->stat_last_ms = now_ms;
        server->stat_frames = 0;
        server->stat_dirty_tiles = 0;
        server->stat_full = 0;
        server->stat_nochange = 0;
        server->stat_work_us = 0;
        server->stat_cpu_us = 0;
    }
}

/* ============================================================
 * vncServerPushNv12 - Convert an NV12 UVC frame directly into the
 * libvncserver framebuffer, updating only changed 32x32 tiles.
 * ============================================================ */
JNIEXPORT void JNICALL Java_com_openterface_AOS_vnc_VncServerNative_vncServerPushNv12(
    JNIEnv *env, jclass clazz, jlong j_handle, jobject j_buffer, jint j_width, jint j_height)
{
    vnc_server_t *server = (vnc_server_t *)j_handle;
    if (!server || !server->running || !server->screen || !server->screen->frameBuffer) return;

    if (j_width != server->width || j_height != server->height) {
        LOGE("Frame size mismatch: server=%dx%d frame=%dx%d",
             server->width, server->height, j_width, j_height);
        return;
    }

    void *data = (*env)->GetDirectBufferAddress(env, j_buffer);
    if (!data) {
        LOGE("Failed to get direct buffer address");
        return;
    }

    /* Must match uvc_yuv_to_nv12() in ConvertHelper.cpp: both Y and UV planes
     * use a 16-byte aligned stride. */
    const int src_stride = (j_width + 15) & ~15;
    const int uv_height = (j_height + 1) / 2;
    const jlong expected = (jlong)src_stride * j_height + (jlong)src_stride * uv_height;
    jlong capacity = (*env)->GetDirectBufferCapacity(env, j_buffer);
    if (capacity != expected) {
        LOGE("Buffer size mismatch: expected %lld, got %lld",
             (long long)expected, (long long)capacity);
        return;
    }

    const long long t_start = now_us();
    const long long t_start_cpu = now_thread_cpu_us();
    const unsigned char *src_y = (const unsigned char *)data;
    const unsigned char *src_uv = src_y + (size_t)src_stride * j_height;
    unsigned char *fb = (unsigned char *)server->screen->frameBuffer;
    const int w = j_width;
    const int h = j_height;
    const int cols = (w + VNC_TILE - 1) / VNC_TILE;
    const int rows = (h + VNC_TILE - 1) / VNC_TILE;
    const unsigned char *prev_y = server->prev_nv12;
    const unsigned char *prev_uv = prev_y + (size_t)src_stride * h;

    /* No viewer: skip the diff scan entirely. prev_nv12 still holds the last
     * frame pushed to any client, so the first frame after a new client
     * connects is diffed against it correctly (or sent full if none yet). */
    if (!server->client_connected) return;

    int full = 0;
    int dirty_tiles = 0;

    if (server->prev_valid) {
        unsigned char *flags = server->tile_flags;
        dirty_tiles = scan_dirty_tiles(src_y, prev_y, src_uv, prev_uv,
                                       src_stride, w, h, cols, rows, flags);
        if (dirty_tiles == 0) {
            /* Nothing visible changed: don't re-send the frame at all. */
            record_push_stats(server, t_start, t_start_cpu, 0, 0, 1);
            return;
        }
        /* If a large part of the screen changed, one full-frame conversion
         * is cheaper than many small ones. */
        if (dirty_tiles * 6 >= cols * rows) {
            full = 1;
        }
        {
            long long tms = now_us() / 1000;
            if (tms - server->last_dirty_log_ms >= 150) {
                server->last_dirty_log_ms = tms;
                LOGI("push dirty: t=%lld tiles=%d full=%d", tms, dirty_tiles, full);
            }
        }
    } else {
        full = 1;
    }

    if (full) {
        int ret = NV12ToABGR(src_y, src_stride, src_uv, src_stride,
                             fb, w * BPP, w, h);
        if (ret != 0) {
            LOGE("NV12ToABGR failed: %d", ret);
            return;
        }
        memcpy(server->prev_nv12, src_y,
               (size_t)src_stride * h + (size_t)src_stride * uv_height);
        server->prev_valid = 1;
        pthread_mutex_lock(&server->dirty_mutex);
        enqueue_full_locked(server);
        pthread_mutex_unlock(&server->dirty_mutex);
        record_push_stats(server, t_start, t_start_cpu, dirty_tiles, 1, 0);
        return;
    }

    unsigned char *prev_w = server->prev_nv12;
    unsigned char *prev_uv_w = prev_w + (size_t)src_stride * h;
    const unsigned char *flags = server->tile_flags;

    for (int ty = 0; ty < rows; ty++) {
        int y0 = ty * VNC_TILE;
        int y1 = y0 + VNC_TILE;
        if (y1 > h) y1 = h;
        int tx = 0;
        while (tx < cols) {
            if (!flags[ty * cols + tx]) {
                tx++;
                continue;
            }
            int tx0 = tx;
            while (tx < cols && flags[ty * cols + tx]) tx++;
            int x0 = tx0 * VNC_TILE;
            int x1 = tx * VNC_TILE;
            if (x1 > w) x1 = w;
            int tw = x1 - x0;
            int th = y1 - y0;

            int ret = NV12ToABGR(src_y + (size_t)y0 * src_stride + x0, src_stride,
                                 src_uv + (size_t)(y0 / 2) * src_stride + x0, src_stride,
                                 fb + (size_t)y0 * w * BPP + (size_t)x0 * BPP, w * BPP,
                                 tw, th);
            if (ret != 0) {
                LOGE("NV12ToABGR tile failed: %d", ret);
                continue;
            }
            for (int yy = y0; yy < y1; yy++) {
                memcpy(prev_w + (size_t)yy * src_stride + x0,
                       src_y + (size_t)yy * src_stride + x0, (size_t)tw);
            }
            int cy1 = (y1 + 1) / 2;
            for (int cy = y0 / 2; cy < cy1; cy++) {
                memcpy(prev_uv_w + (size_t)cy * src_stride + x0,
                       src_uv + (size_t)cy * src_stride + x0, (size_t)tw);
            }
            pthread_mutex_lock(&server->dirty_mutex);
            enqueue_rect_locked(server, x0, y0, x1, y1);
            pthread_mutex_unlock(&server->dirty_mutex);
        }
    }
    record_push_stats(server, t_start, t_start_cpu, dirty_tiles, 0, 0);
}

/* ============================================================
 * vncServerIsRunning
 * ============================================================ */
JNIEXPORT jboolean JNICALL Java_com_openterface_AOS_vnc_VncServerNative_vncServerIsRunning(
    JNIEnv *env, jclass clazz, jlong j_handle)
{
    vnc_server_t *server = (vnc_server_t *)j_handle;
    if (!server) return JNI_FALSE;
    return server->running ? JNI_TRUE : JNI_FALSE;
}

/* ============================================================
 * vncServerSetCallbacks - Set Java callback object
 * ============================================================ */
JNIEXPORT void JNICALL Java_com_openterface_AOS_vnc_VncServerNative_vncServerSetCallbacks(
    JNIEnv *env, jclass clazz, jlong j_handle, jobject callbacks)
{
    vnc_server_t *server = (vnc_server_t *)j_handle;
    if (!server) return;

    if (server->java_callbacks) {
        (*env)->DeleteGlobalRef(env, server->java_callbacks);
    }

    server->java_callbacks = (*env)->NewGlobalRef(env, callbacks);

    /* Cache method IDs */
    jclass cb_class = (*env)->GetObjectClass(env, callbacks);
    mid_on_client_connected = (*env)->GetMethodID(env, cb_class, "onClientConnected", "(Ljava/lang/String;)V");
    mid_on_client_disconnected = (*env)->GetMethodID(env, cb_class, "onClientDisconnected", "(Ljava/lang/String;)V");
    mid_on_pointer_event = (*env)->GetMethodID(env, cb_class, "onPointerEvent", "(III)V");
    mid_on_keyboard_event = (*env)->GetMethodID(env, cb_class, "onKeyboardEvent", "(IZ)V");
    (*env)->DeleteLocalRef(env, cb_class);
}

/* ============================================================
 * VNC Server Main Loop
 * ============================================================ */
static void *vnc_server_thread(void *arg) {
    vnc_server_t *server = (vnc_server_t *)arg;

    LOGI("VNC server thread started");

    /* Initialize the server */
    rfbInitServer(server->screen);

    /* Run the main loop. Keep the poll interval short (5 ms) so dirty rects
     * queued by the capture thread are marked promptly without waiting for a
     * 50 ms select() timeout. */
    while (server->running) {
        long long a = now_us();
        rfbProcessEvents(server->screen, 5000);
        long long b = now_us();
        if (server->client_connected && b - a > 12000) {
            long long tms = b / 1000;
            if (tms - server->last_proc_log_ms >= 100) {
                server->last_proc_log_ms = tms;
                LOGI("processEvents: t=%lld..%lld took %lldus", a / 1000, tms, b - a);
            }
        }
        drain_dirty_rects(server);
    }

    LOGI("VNC server thread exiting");
    return NULL;
}

/* ============================================================
 * libvncserver Callbacks
 * ============================================================ */

static enum rfbNewClientAction client_connected(rfbClientPtr cl) {
    vnc_server_t *server = (vnc_server_t *)cl->screen->screenData;
    if (!server) return RFB_CLIENT_ACCEPT;

    server->client_connected = 1;

    /* Store client data for disconnect callback */
    client_data_t *cd = malloc(sizeof(client_data_t));
    cd->server = server;
    strncpy(cd->client_host, cl->host, sizeof(cd->client_host) - 1);
    cd->client_host[sizeof(cd->client_host) - 1] = '\0';
    cl->clientData = cd;

    LOGI("Client connected: %s (server encoding setting: %d)",
         cd->client_host, server->preferred_encoding);

    /* Log actual negotiated encoding */
    {
        const char *enc_name = "Unknown";
        switch (cl->preferredEncoding) {
            case 0:  enc_name = "Raw"; break;
            case 5:  enc_name = "Hextile"; break;
            case 6:  enc_name = "Zlib"; break;
            case 7:  enc_name = "Tight"; break;
            case 8:  enc_name = "ZlibHex"; break;
            case 16: enc_name = "ZRLE"; break;
            case 17: enc_name = "ZYWRLE"; break;
            default: enc_name = "Other"; break;
        }
        LOGI("Client negotiated encoding: %s (%d)", enc_name, cl->preferredEncoding);
    }

    /* Register client_gone hook */
    cl->clientGoneHook = client_gone;

    /* Call Java callback */
    int need_detach = 0;
    JNIEnv *env = get_jni_env(server, &need_detach);
    if (!env) {
        return RFB_CLIENT_ACCEPT;
    }

    jstring ip = (*env)->NewStringUTF(env, cd->client_host);
    (*env)->CallVoidMethod(env, server->java_callbacks, mid_on_client_connected, ip);
    (*env)->DeleteLocalRef(env, ip);

    release_jni_env(server, need_detach);

    LOGI("Client connected callback done");
    return RFB_CLIENT_ACCEPT;
}

/* Helper to report encoding from a client, called once per client when first input arrives */
static void report_client_encoding(rfbClientPtr cl) {
    if (!cl->clientData) return;
    client_data_t *cd = (client_data_t *)cl->clientData;
    if (cd->has_reported_encoding) return;
    cd->has_reported_encoding = 1;

    vnc_server_t *server = cd->server;
    int enc = cl->preferredEncoding;
    const char *enc_name = "Unknown";
    switch (enc) {
        case 0:  enc_name = "Raw"; break;
        case 5:  enc_name = "Hextile"; break;
        case 6:  enc_name = "Zlib"; break;
        case 7:  enc_name = "Tight"; break;
        case 8:  enc_name = "ZlibHex"; break;
        case 16: enc_name = "ZRLE"; break;
        case 17: enc_name = "ZYWRLE"; break;
        default: enc_name = "Other"; break;
    }

    int need_detach = 0;
    JNIEnv *env = get_jni_env(server, &need_detach);
    if (!env) {
        return;
    }

    jstring j_enc = (*env)->NewStringUTF(env, enc_name);
    /* Call onEncodingChanged(ip, encoding_name) on the Java callback object */
    jmethodID mid = (*env)->GetMethodID(env, (*env)->GetObjectClass(env, server->java_callbacks),
                                         "onEncodingChanged", "(Ljava/lang/String;Ljava/lang/String;)V");
    if (mid != NULL) {
        jstring j_ip = (*env)->NewStringUTF(env, cd->client_host);
        (*env)->CallVoidMethod(env, server->java_callbacks, mid, j_ip, j_enc);
        (*env)->DeleteLocalRef(env, j_ip);
    } else {
        LOGE("onEncodingChanged method not found");
    }
    (*env)->DeleteLocalRef(env, j_enc);

    release_jni_env(server, need_detach);
    LOGI("Client %s using encoding: %s (%d)", cd->client_host, enc_name, enc);
}

/* Client gone callback - called when client disconnects */
static void client_gone(rfbClientPtr cl) {
    if (cl->clientData) {
        client_data_t *cd = (client_data_t *)cl->clientData;
        cl->clientData = NULL;  /* prevent double-free if called again */
        vnc_server_t *server = cd->server;

        server->client_connected = 0;

        int need_detach = 0;
        JNIEnv *env = get_jni_env(server, &need_detach);
        if (env) {
            jstring ip = (*env)->NewStringUTF(env, cd->client_host);
            (*env)->CallVoidMethod(env, server->java_callbacks, mid_on_client_disconnected, ip);
            (*env)->DeleteLocalRef(env, ip);
            release_jni_env(server, need_detach);
        }

        LOGI("Client disconnected: %s", cd->client_host);
        free(cd);
    }
}

static void ptr_input(int buttonMask, int x, int y, rfbClientPtr cl) {
    LOGI("ptr_input: t=%lld button=%d x=%d y=%d clientData=%p", now_us() / 1000, buttonMask, x, y, cl->clientData);
    report_client_encoding(cl);
    if (cl->clientData) {
        client_data_t *cd = (client_data_t *)cl->clientData;
        vnc_server_t *server = cd->server;

        int need_detach = 0;
        JNIEnv *env = get_jni_env(server, &need_detach);
        if (!env) {
            LOGE("ptr_input: AttachCurrentThread failed");
            return;
        }

        if (mid_on_pointer_event == NULL) {
            LOGE("ptr_input: mid_on_pointer_event is NULL");
            release_jni_env(server, need_detach);
            return;
        }

        (*env)->CallVoidMethod(env, server->java_callbacks, mid_on_pointer_event,
                              (jint)buttonMask, (jint)x, (jint)y);
        LOGI("ptr_input: Java callback called");

        release_jni_env(server, need_detach);
    } else {
        LOGE("ptr_input: clientData is NULL");
    }
}

static void kbd_input(rfbBool down, rfbKeySym keySym, rfbClientPtr cl) {
    LOGI("kbd_input: down=%d keySym=0x%x clientData=%p", down, (int)keySym, cl->clientData);
    report_client_encoding(cl);
    if (cl->clientData) {
        client_data_t *cd = (client_data_t *)cl->clientData;
        vnc_server_t *server = cd->server;

        int need_detach = 0;
        JNIEnv *env = get_jni_env(server, &need_detach);
        if (!env) {
            LOGE("kbd_input: AttachCurrentThread failed");
            return;
        }

        if (mid_on_keyboard_event == NULL) {
            LOGE("kbd_input: mid_on_keyboard_event is NULL");
            release_jni_env(server, need_detach);
            return;
        }

        (*env)->CallVoidMethod(env, server->java_callbacks, mid_on_keyboard_event,
                              (jint)keySym, (jboolean)(down ? JNI_TRUE : JNI_FALSE));
        LOGI("kbd_input: Java callback called");

        release_jni_env(server, need_detach);
    } else {
        LOGE("kbd_input: clientData is NULL");
    }
}
