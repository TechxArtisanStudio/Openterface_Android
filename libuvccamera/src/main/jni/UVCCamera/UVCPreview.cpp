/*
 * UVCCamera
 * library and sample to access to UVC web camera on non-rooted Android device
 *
 * Copyright (c) 2014-2017 saki t_saki@serenegiant.com
 *
 * File name: UVCPreview.cpp
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 * All files in the folder are under this Apache License, Version 2.0.
 * Files in the jni/libjpeg, jni/libusb, jin/libuvc, jni/rapidjson folder may have a different license, see the respective files.
*/

#include <stdlib.h>
#include <linux/time.h>
#include <unistd.h>

#ifndef LOG_NDEBUG
#define  LOCAL_DEBUG 1
#endif

#include "utilbase.h"
#include "UVCPreview.h"
#include "libuvc_internal.h"

#include "HwMjpegDecoder.h"

#include <time.h>

static inline long long now_ns() {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long long) ts.tv_sec * 1000000000LL + ts.tv_nsec;
}

// --- diagnostics: frame pipeline timing, reported every 3 s ---
static volatile long long g_uvc_rx_ns = 0;
static long long g_ps_last_ms = 0;
static int g_ps_frames = 0;
static double g_ps_wait = 0, g_ps_dec = 0, g_ps_draw = 0, g_ps_age = 0;
static void preview_stats_add(long long wait_ns, long long dec_ns, long long draw_ns, long long age_ns) {
    long long now_ms = now_ns() / 1000000;
    if (g_ps_last_ms == 0) g_ps_last_ms = now_ms;
    if (age_ns < 0) age_ns = 0;
    g_ps_frames++;
    g_ps_wait += wait_ns / 1e6;
    g_ps_dec += dec_ns / 1e6;
    g_ps_draw += draw_ns / 1e6;
    g_ps_age += age_ns / 1e6;
    if (now_ms - g_ps_last_ms >= 3000) {
        int n = g_ps_frames ? g_ps_frames : 1;
        long long span = now_ms - g_ps_last_ms;
        LOGI("preview stats: %d frames/%lldms (%.1f fps), avgWait=%.1fms avgDecode=%.1fms avgDraw=%.1fms avgAge=%.1fms",
             g_ps_frames, span, g_ps_frames * 1000.0 / span,
             g_ps_wait / n, g_ps_dec / n, g_ps_draw / n, g_ps_age / n);
        g_ps_last_ms = now_ms;
        g_ps_frames = 0;
        g_ps_wait = g_ps_dec = g_ps_draw = g_ps_age = 0;
    }
}

static long long g_cb_last_ms = 0;
static int g_cb_frames = 0;
static double g_cb_conv = 0, g_cb_java = 0;
static void callback_stats_add(long long conv_ns, long long java_ns) {
    long long now_ms = now_ns() / 1000000;
    if (g_cb_last_ms == 0) g_cb_last_ms = now_ms;
    g_cb_frames++;
    g_cb_conv += conv_ns / 1e6;
    g_cb_java += java_ns / 1e6;
    if (now_ms - g_cb_last_ms >= 3000) {
        int n = g_cb_frames ? g_cb_frames : 1;
        LOGI("callback stats: %d frames, avgConvert=%.2fms avgJava=%.2fms",
             g_cb_frames, g_cb_conv / n, g_cb_java / n);
        g_cb_last_ms = now_ms;
        g_cb_frames = 0;
        g_cb_conv = g_cb_java = 0;
    }
}

#define MAX_FRAME 4
// RGBA_8888/RGBX_8888:4
// RGB_565:2
#define PREVIEW_PIXEL_BYTES 4
// Peak live frames: up to MAX_FRAME queued raw frames + 1 raw frame being
// converted + 1 RGBX preview frame + 1 RGBX frame in the capture slot +
// 1 RGBX frame + 1 callback frame held by the capture thread = 9.
// The previous MAX_FRAME + 2 (6) starved the pool, so every frame fell back
// to posix_memalign/free of a 4-8 MB buffer (mmap + page faults each frame).
#define FRAME_POOL_SZ MAX_FRAME + 8

UVCPreview::UVCPreview(uvc_device_handle_t *devh)
        : mPreviewWindow(NULL),
          mCaptureWindow(NULL),
          mDeviceHandle(devh),
          requestWidth(DEFAULT_PREVIEW_WIDTH),
          requestHeight(DEFAULT_PREVIEW_HEIGHT),
          requestFormatType(DEFAULT_PREVIEW_FORMAT_TYPE),
          requestFps(DEFAULT_PREVIEW_FPS),
          frameWidth(DEFAULT_PREVIEW_WIDTH),
          frameHeight(DEFAULT_PREVIEW_HEIGHT),
          frameBytes(DEFAULT_PREVIEW_WIDTH * DEFAULT_PREVIEW_HEIGHT * 2),    // YUYV
          frameFormatType(DEFAULT_PREVIEW_FRAME_TYPE),
          previewBytes(DEFAULT_PREVIEW_WIDTH * DEFAULT_PREVIEW_HEIGHT * PREVIEW_PIXEL_BYTES),
          previewFormat(WINDOW_FORMAT_RGBA_8888),
          mIsRunning(false),
          mIsCapturing(false),
          captureQueu(NULL),
          mFrameCallbackObj(NULL),
          mFrameCallbackFunc(NULL),
          callbackPixelBytes(2),
          mHeldFrame(NULL),
          mHeldRecycled(false),
          preview_thread(0),
          capture_thread(0) {

    ENTER();
    pthread_cond_init(&preview_sync, NULL);
    pthread_mutex_init(&preview_mutex, NULL);
//
    pthread_cond_init(&capture_sync, NULL);
    pthread_mutex_init(&capture_mutex, NULL);
    pthread_mutex_init(&callback_mutex, NULL);
//	
    pthread_mutex_init(&pool_mutex, NULL);
    EXIT();
}

UVCPreview::~UVCPreview() {

    ENTER();
    if (mPreviewWindow)
        ANativeWindow_release(mPreviewWindow);
    mPreviewWindow = NULL;
    if (mCaptureWindow)
        ANativeWindow_release(mCaptureWindow);
    mCaptureWindow = NULL;
    mFrameCallbackObj = NULL;
    iframecallback_fields.onFrame = NULL;
    clearPreviewFrame();
    clearCaptureFrame();
    clear_pool();
    pthread_mutex_destroy(&preview_mutex);
    pthread_cond_destroy(&preview_sync);
    pthread_mutex_destroy(&capture_mutex);
    pthread_cond_destroy(&capture_sync);
    pthread_mutex_destroy(&callback_mutex);
    pthread_mutex_destroy(&pool_mutex);
    EXIT();
}

/**
 * get uvc_frame_t from frame pool
 * if pool is empty, create new frame
 * this function does not confirm the frame size
 * and you may need to confirm the size
 */
uvc_frame_t *UVCPreview::get_frame(size_t data_bytes) {
    uvc_frame_t *frame = NULL;
    // Allocate every pooled frame at the RGBX preview size so the pool never
    // mixes tiny compressed-MJPEG buffers with 8 MB RGBX buffers. Previously
    // each MJPEG payload was slightly larger than the last, so the old lookup
    // kept allocating new small frames until the pool was full; large preview
    // frames were then dropped on recycle and re-allocated every frame
    // (posix_memalign/free of 8 MB per frame, burning most of a CPU core).
    // Pages of each buffer are only committed when written, so small payloads
    // stored in a large buffer still touch only a few hundred KB.
    const size_t uniform = (size_t) frameWidth * frameHeight * PREVIEW_PIXEL_BYTES;
    if (frameWidth > 0 && frameHeight > 0 && data_bytes < uniform) {
        data_bytes = uniform;
    }
    pthread_mutex_lock(&pool_mutex);
    {
        if (!mFramePool.isEmpty()) {
            frame = mFramePool.last();
            if (frame->data_capacity < data_bytes) {
                // Frame is too small, free it and allocate a new one
                uvc_free_frame(frame);
                frame = NULL;
            }
        }
    }
    pthread_mutex_unlock(&pool_mutex);
    if UNLIKELY(!frame) {
        LOGI("allocate new frame");
        frame = uvc_allocate_frame(data_bytes);
    }
    return frame;
}

void UVCPreview::recycle_frame(uvc_frame_t *frame) {
    pthread_mutex_lock(&pool_mutex);
    if (frame == mHeldFrame) {
        // Preview thread is still drawing from this frame; pool it in
        // release_held_frame() once the draw finishes.
        mHeldRecycled = true;
        frame = NULL;
    } else if (LIKELY(mFramePool.size() < FRAME_POOL_SZ)) {
        mFramePool.put(frame);
        frame = NULL;
    }
    pthread_mutex_unlock(&pool_mutex);
    if (UNLIKELY(frame)) {
        uvc_free_frame(frame);
    }
}

void UVCPreview::hold_frame(uvc_frame_t *frame) {
    pthread_mutex_lock(&pool_mutex);
    mHeldFrame = frame;
    mHeldRecycled = false;
    pthread_mutex_unlock(&pool_mutex);
}

void UVCPreview::release_held_frame() {
    uvc_frame_t *to_recycle = NULL;
    pthread_mutex_lock(&pool_mutex);
    if (mHeldFrame) {
        if (mHeldRecycled) {
            to_recycle = mHeldFrame;
        }
        mHeldFrame = NULL;
        mHeldRecycled = false;
    }
    if (to_recycle && mFramePool.size() < FRAME_POOL_SZ) {
        mFramePool.put(to_recycle);
        to_recycle = NULL;
    }
    pthread_mutex_unlock(&pool_mutex);
    if (UNLIKELY(to_recycle)) {
        uvc_free_frame(to_recycle);
    }
}


void UVCPreview::init_pool(size_t data_bytes) {
    ENTER();

    clear_pool();
    pthread_mutex_lock(&pool_mutex);
    {
        for (int i = 0; i < FRAME_POOL_SZ; i++) {
            mFramePool.put(uvc_allocate_frame(data_bytes));
        }
    }
    pthread_mutex_unlock(&pool_mutex);

    EXIT();
}

void UVCPreview::clear_pool() {
    ENTER();

    pthread_mutex_lock(&pool_mutex);
    {
        const int n = mFramePool.size();
        for (int i = 0; i < n; i++) {
            uvc_free_frame(mFramePool[i]);
        }
        mFramePool.clear();
    }
    pthread_mutex_unlock(&pool_mutex);
    EXIT();
}

inline const bool UVCPreview::isRunning() const { return mIsRunning; }

static uvc_frame_format getFrameFormatByType(int frameType) {
    enum uvc_frame_format frame_format;

    switch (frameType) {
        case UVC_VS_FRAME_UNCOMPRESSED:
            frame_format = UVC_FRAME_FORMAT_UNCOMPRESSED;
            break;
        case UVC_VS_FRAME_MJPEG:
            frame_format = UVC_FRAME_FORMAT_MJPEG;
            break;
        case UVC_VS_FRAME_FRAME_BASED:
            frame_format = UVC_FRAME_FORMAT_H264;
            break;
        default:
            frame_format = UVC_FRAME_FORMAT_YUYV;
            break;
    }

    return frame_format;
}

int UVCPreview::setPreviewSize(int width, int height, int frameType, int fps) {
    ENTER();

    int result = 0;

    enum uvc_frame_format frame_format = getFrameFormatByType(frameType);

    requestWidth = width;
    requestHeight = height;
    requestFps = fps;
    requestFormatType = frameType;

    uvc_stream_ctrl_t ctrl;
    result = uvc_get_stream_ctrl_format_size(
            mDeviceHandle, &ctrl,
            frame_format,
            width, height, fps);

#if LOCAL_DEBUG
    uvc_print_stream_ctrl(&ctrl, stderr);
#endif

    RETURN(result, int);
}

int UVCPreview::setPreviewDisplay(ANativeWindow *preview_window) {
    ENTER();
    pthread_mutex_lock(&preview_mutex);
    {
        if (mPreviewWindow != preview_window) {
            if (mPreviewWindow)
                ANativeWindow_release(mPreviewWindow);
            mPreviewWindow = preview_window;
            if (LIKELY(mPreviewWindow)) {
                ANativeWindow_setBuffersGeometry(mPreviewWindow,
                                                 frameWidth, frameHeight, previewFormat);
            }
        }
    }
    pthread_mutex_unlock(&preview_mutex);
    RETURN(0, int);
}

int UVCPreview::setFrameCallback(JNIEnv *env, jobject frame_callback_obj, int pixel_format) {

    ENTER();
    pthread_mutex_lock(&capture_mutex);
    {
        bool wasCapturing = isRunning() && isCapturing();
        if (wasCapturing) {
            mIsCapturing = false;
            if (mFrameCallbackObj) {
                pthread_cond_signal(&capture_sync);
                pthread_cond_wait(&capture_sync, &capture_mutex);    // wait finishing capturing
            }
        }
        pthread_mutex_lock(&callback_mutex);
        if (!env->IsSameObject(mFrameCallbackObj, frame_callback_obj)) {
            iframecallback_fields.onFrame = NULL;
            if (mFrameCallbackObj) {
                env->DeleteGlobalRef(mFrameCallbackObj);
            }
            mFrameCallbackObj = frame_callback_obj;
            if (frame_callback_obj) {
                // get method IDs of Java object for callback
                jclass clazz = env->GetObjectClass(frame_callback_obj);
                if (LIKELY(clazz)) {
                    iframecallback_fields.onFrame = env->GetMethodID(clazz,
                                                                     "onFrame",
                                                                     "(Ljava/nio/ByteBuffer;)V");
                } else {
                    LOGW("failed to get object class");
                }
                env->ExceptionClear();
                if (!iframecallback_fields.onFrame) {
                    LOGE("Can't find IFrameCallback#onFrame");
                    env->DeleteGlobalRef(frame_callback_obj);
                    mFrameCallbackObj = frame_callback_obj = NULL;
                }
            }
        }
        if (frame_callback_obj) {
            mPixelFormat = pixel_format;
            callbackPixelFormatChanged();
        }
        pthread_mutex_unlock(&callback_mutex);
        // Restart capturing if it was running before
        if (wasCapturing && frame_callback_obj) {
            mIsCapturing = true;
            pthread_cond_signal(&capture_sync);
        }
    }
    pthread_mutex_unlock(&capture_mutex);
    RETURN(0, int);
}

void UVCPreview::callbackPixelFormatChanged() {
    mFrameCallbackFunc = NULL;
    const size_t sz = frameWidth * frameHeight;
    switch (mPixelFormat) {
        case PIXEL_FORMAT_RAW:
            LOGI("PIXEL_FORMAT_RAW:");
            callbackPixelBytes = sz * 2;
            mFrameCallbackFunc = uvc_rgbx_to_yuyv;
            break;
        case PIXEL_FORMAT_YUV:
            LOGI("PIXEL_FORMAT_YUV:");
            callbackPixelBytes = sz * 2;
            mFrameCallbackFunc = uvc_rgbx_to_yuyv;
            break;
        case PIXEL_FORMAT_NV12:
            LOGI("PIXEL_FORMAT_NV12:");
            mFrameCallbackFunc = uvc_rgbx_to_nv12;
            callbackPixelBytes = (sz * 3) / 2;
            break;
        case PIXEL_FORMAT_NV21:
            LOGI("PIXEL_FORMAT_NV21:");
            mFrameCallbackFunc = uvc_rgbx_to_nv21;
            callbackPixelBytes = (sz * 3) / 2;
            break;
        case PIXEL_FORMAT_RGB:
            LOGI("PIXEL_FORMAT_RGB:");
            mFrameCallbackFunc = uvc_rgbx_to_rgb;
            callbackPixelBytes = sz * 3;
            break;
        case PIXEL_FORMAT_RGB565:
            LOGI("PIXEL_FORMAT_RGB565:");
            mFrameCallbackFunc = uvc_rgbx_to_rgb565;
            callbackPixelBytes = sz * 2;
            break;
        case PIXEL_FORMAT_RGBX:
            LOGI("PIXEL_FORMAT_RGBX:");
            callbackPixelBytes = sz * 4;
            break;
        case PIXEL_FORMAT_BGR:
            LOGI("PIXEL_FORMAT_BGR:");
            mFrameCallbackFunc = uvc_rgbx_to_bgr;
            callbackPixelBytes = sz * 3;
            break;
    }
}

void UVCPreview::clearDisplay() {
    ENTER();

    ANativeWindow_Buffer buffer;
    pthread_mutex_lock(&capture_mutex);
    {
        if (LIKELY(mCaptureWindow)) {
            if (LIKELY(ANativeWindow_lock(mCaptureWindow, &buffer, NULL) == 0)) {
                uint8_t *dest = (uint8_t *) buffer.bits;
                const size_t bytes = buffer.width * PREVIEW_PIXEL_BYTES;
                const int stride = buffer.stride * PREVIEW_PIXEL_BYTES;
                for (int i = 0; i < buffer.height; i++) {
                    memset(dest, 0, bytes);
                    dest += stride;
                }
                ANativeWindow_unlockAndPost(mCaptureWindow);
            }
        }
    }
    pthread_mutex_unlock(&capture_mutex);
    pthread_mutex_lock(&preview_mutex);
    {
        if (LIKELY(mPreviewWindow)) {
            if (LIKELY(ANativeWindow_lock(mPreviewWindow, &buffer, NULL) == 0)) {
                uint8_t *dest = (uint8_t *) buffer.bits;
                const size_t bytes = buffer.width * PREVIEW_PIXEL_BYTES;
                const int stride = buffer.stride * PREVIEW_PIXEL_BYTES;
                for (int i = 0; i < buffer.height; i++) {
                    memset(dest, 0, bytes);
                    dest += stride;
                }
                ANativeWindow_unlockAndPost(mPreviewWindow);
            }
        }
    }
    pthread_mutex_unlock(&preview_mutex);

    EXIT();
}

int UVCPreview::startPreview() {
    ENTER();

    int result = EXIT_FAILURE;
    if (!isRunning()) {
        mIsRunning = true;
        pthread_mutex_lock(&preview_mutex);
        {
            if (LIKELY(mPreviewWindow)) {
                preview_thread = 0;
                result = pthread_create(&preview_thread, NULL, preview_thread_func, (void *) this);
                if (LIKELY(result == EXIT_SUCCESS)) {
                    pthread_setname_np(preview_thread, "preview_thread");
                } else {
                    preview_thread = 0;
                }
            }
        }
        pthread_mutex_unlock(&preview_mutex);
        if (UNLIKELY(result != EXIT_SUCCESS)) {
            LOGW("UVCCamera::window does not exist/already running/could not create thread etc.");
            mIsRunning = false;
            pthread_mutex_lock(&preview_mutex);
            {
                pthread_cond_signal(&preview_sync);
            }
            pthread_mutex_unlock(&preview_mutex);
        }
    }
    RETURN(result, int);
}

int UVCPreview::stopPreview() {
    ENTER();
    bool b = isRunning();
    if (LIKELY(b)) {
        mIsRunning = false;
        pthread_cond_signal(&preview_sync);
        pthread_cond_signal(&capture_sync);

        // Join the preview thread first: do_preview() creates capture_thread from
        // inside the preview thread, so after preview_thread has been joined the
        // capture_thread handle is either 0 or a valid, joinable thread. Joining
        // capture_thread first could pick up the stale handle of a thread that had
        // already been joined in a previous stopPreview(), which makes bionic abort
        // with "invalid pthread_t passed to pthread_join".
        pthread_t pv = preview_thread;
        preview_thread = 0;
        if (pv && pthread_join(pv, NULL) != EXIT_SUCCESS) {
            LOGW("UVCPreview::terminate preview thread: pthread_join failed");
        }
        pthread_t cp = capture_thread;
        capture_thread = 0;
        if (cp && pthread_join(cp, NULL) != EXIT_SUCCESS) {
            LOGW("UVCPreview::terminate capture thread: pthread_join failed");
        }
        clearDisplay();
    }
    clearPreviewFrame();
    clearCaptureFrame();
    pthread_mutex_lock(&preview_mutex);
    if (mPreviewWindow) {
        ANativeWindow_release(mPreviewWindow);
        mPreviewWindow = NULL;
    }
    pthread_mutex_unlock(&preview_mutex);
    pthread_mutex_lock(&capture_mutex);
    if (mCaptureWindow) {
        ANativeWindow_release(mCaptureWindow);
        mCaptureWindow = NULL;
    }
    pthread_mutex_unlock(&capture_mutex);
    RETURN(0, int);
}

//**********************************************************************
//
//**********************************************************************
void UVCPreview::uvc_preview_frame_callback(uvc_frame_t *frame, void *vptr_args) {
    UVCPreview *preview = reinterpret_cast<UVCPreview *>(vptr_args);
    if UNLIKELY(!preview->isRunning() || !frame || !frame->frame_format || !frame->data ||
                !frame->data_bytes)
        return;
//    if (UNLIKELY(
//            ((frame->frame_format != UVC_FRAME_FORMAT_MJPEG)
//             && (frame->data_bytes < preview->frameBytes))
//            || (frame->width != preview->frameWidth) || (frame->height != preview->frameHeight))) {
//
//#if LOCAL_DEBUG
//        LOGD("broken frame!:format=%d,actual_bytes=%d/%d(%d,%d/%d,%d)",
//             frame->frame_format, frame->data_bytes, preview->frameBytes,
//             frame->width, frame->height, preview->frameWidth, preview->frameHeight);
//#endif
//        return;
//    }
    if (LIKELY(preview->isRunning())) {
        g_uvc_rx_ns = now_ns();
        uvc_frame_t *copy = preview->get_frame(frame->data_bytes);
        if (UNLIKELY(!copy)) {
#if LOCAL_DEBUG
            LOGE("uvc_callback:unable to allocate duplicate frame!");
#endif
            return;
        }
        uvc_error_t ret = uvc_duplicate_frame(frame, copy);
        if (UNLIKELY(ret)) {
            preview->recycle_frame(copy);
            return;
        }
        preview->addPreviewFrame(copy);
    }
}

void UVCPreview::addPreviewFrame(uvc_frame_t *frame) {

    pthread_mutex_lock(&preview_mutex);
    if (isRunning() && (previewFrames.size() < MAX_FRAME)) {
        previewFrames.put(frame);
        frame = NULL;
        pthread_cond_signal(&preview_sync);
    }
    pthread_mutex_unlock(&preview_mutex);
    if (frame) {
        recycle_frame(frame);
    }
}

uvc_frame_t *UVCPreview::waitPreviewFrame() {
    uvc_frame_t *frame = NULL;
    pthread_mutex_lock(&preview_mutex);
    {
        if (!previewFrames.size()) {
            pthread_cond_wait(&preview_sync, &preview_mutex);
        }
        if (LIKELY(isRunning() && previewFrames.size() > 0)) {
            // Real-time preview/callback: always consume the newest frame and
            // discard older queued ones. With a FIFO pop the decoder (and thus
            // VNC/WebRTC frame callbacks) falls behind live input by up to
            // MAX_FRAME frames whenever decode is slower than the camera rate,
            // adding ~100-200 ms of cursor/input latency.
            while (previewFrames.size() > 1) {
                uvc_frame_t *stale = previewFrames.remove(0);
                recycle_frame(stale);
            }
            frame = previewFrames.remove(0);
        }
    }
    pthread_mutex_unlock(&preview_mutex);
    return frame;
}

void UVCPreview::clearPreviewFrame() {
    pthread_mutex_lock(&preview_mutex);
    {
        for (int i = 0; i < previewFrames.size(); i++)
            recycle_frame(previewFrames[i]);
        previewFrames.clear();
    }
    pthread_mutex_unlock(&preview_mutex);
}

void *UVCPreview::preview_thread_func(void *vptr_args) {
    int result;

    ENTER();
    UVCPreview *preview = reinterpret_cast<UVCPreview *>(vptr_args);
    if (LIKELY(preview)) {
        uvc_stream_ctrl_t ctrl;
        result = preview->prepare_preview(&ctrl);
        if (LIKELY(!result)) {
            preview->do_preview(&ctrl);
        }
    }
    PRE_EXIT();
    pthread_exit(NULL);
}

int UVCPreview::prepare_preview(uvc_stream_ctrl_t *ctrl) {
    uvc_error_t result;

    ENTER();
    result = uvc_get_stream_ctrl_format_size(mDeviceHandle, ctrl,
                                             getFrameFormatByType(requestFormatType),
                                             requestWidth, requestHeight,
                                             requestFps
    );
    if (LIKELY(!result)) {
#if LOCAL_DEBUG
        uvc_print_stream_ctrl(ctrl, stderr);
#endif
        uvc_frame_desc_t *frame_desc;
        frame_desc = uvc_find_frame_desc(mDeviceHandle, ctrl->bFormatIndex, ctrl->bFrameIndex);
        if (LIKELY(!result)) {
            frameWidth = frame_desc->wWidth;
            frameHeight = frame_desc->wHeight;
            frameFormatType = frame_desc->bDescriptorSubtype;
            LOGI("frameSize=(%d,%d)@%s", frameWidth, frameHeight,
                 (requestFormatType == UVC_VS_FRAME_MJPEG ? "MJPEG" : "YUYV"));
            pthread_mutex_lock(&preview_mutex);
            if (LIKELY(mPreviewWindow)) {
                ANativeWindow_setBuffersGeometry(mPreviewWindow,
                                                 frameWidth, frameHeight, previewFormat);
            }
            pthread_mutex_unlock(&preview_mutex);
        } else {
            frameWidth = requestWidth;
            frameHeight = requestHeight;
            frameFormatType = requestFormatType;
        }
        frameBytes = frameWidth * frameHeight * (frameFormatType == UVC_VS_FRAME_MJPEG ? 4 : 2);
        previewBytes = frameWidth * frameHeight * PREVIEW_PIXEL_BYTES;
    } else {
        LOGE("could not negotiate with camera:err=%d", result);
    }
    RETURN(result, int);
}

void UVCPreview::do_preview(uvc_stream_ctrl_t *ctrl) {
    ENTER();

//    time_t c_start, c_end;

    uvc_frame_t *frame = NULL;
    uvc_frame_t *frame_yuv = NULL;
    uvc_frame_t *frame_mjpeg = NULL;
    int result = uvc_start_streaming(
            mDeviceHandle, ctrl, uvc_preview_frame_callback, (void *) this, 0);

    if (LIKELY(!result)) {
        clearPreviewFrame();
        if (LIKELY(isRunning())) {
            capture_thread = 0;
            if (LIKELY(pthread_create(&capture_thread, NULL, capture_thread_func, (void *) this) == EXIT_SUCCESS)) {
                pthread_setname_np(capture_thread, "capture_thread");
            } else {
                capture_thread = 0;
            }
        }

#if LOCAL_DEBUG
        LOGI("Streaming...");
#endif
        if (frameFormatType == UVC_VS_FRAME_MJPEG) {
            // MJPEG mode: hardware decode (runtime detected) with automatic
            // fallback to the software TurboJPEG decoder.
            HwMjpegDecoder hw_dec;
            int bench_samples = 0;
            double bench_hw_ns = 0.0, bench_sw_ns = 0.0;
            for (; LIKELY(isRunning());) {
                long long t_loop = now_ns();
                frame_mjpeg = waitPreviewFrame();
                long long t_got = now_ns();
                if (LIKELY(frame_mjpeg)) {
                    frame = get_frame(
                            frame_mjpeg->width * frame_mjpeg->height * PREVIEW_PIXEL_BYTES);
                    if (UNLIKELY(!frame)) {
                        recycle_frame(frame_mjpeg);
                        continue;
                    }
                    long long t0 = now_ns();
                    bool decoded = false;

                    // 1) hardware path (only if detected + not disabled)
                    if (!hw_dec.isDisabled()) {
                        if (hw_dec.decode(frame_mjpeg, frame) == 0) {
                            long long hw_done = now_ns();
                            decoded = true;
                            if (hw_dec.needsBenchmark()) {
                                // Self-test: compare averaged hardware vs software
                                // decode time on the same real frames. Hardware must
                                // be clearly faster, otherwise disable it.
                                uvc_frame_t *sw_frame = get_frame(
                                        frame_mjpeg->width * frame_mjpeg->height * PREVIEW_PIXEL_BYTES);
                                if (LIKELY(sw_frame != NULL)) {
                                    long long s0 = now_ns();
                                    int sw_res = uvc_mjpeg2yuv_tj(frame_mjpeg, sw_frame);
                                    long long sw_ns = now_ns() - s0;
                                    if (sw_res == UVC_SUCCESS) {
                                        bench_samples++;
                                        bench_hw_ns += (double) (hw_done - t0);
                                        bench_sw_ns += (double) sw_ns;
                                        if (bench_samples >= 5) {
                                            double hw_avg = bench_hw_ns / bench_samples;
                                            double sw_avg = bench_sw_ns / bench_samples;
                                            if (hw_avg * 10.0 >= sw_avg * 9.5) {
                                                LOGI("HwMjpeg self-test: hw=%.2fms sw=%.2fms over %d frames -> software",
                                                     hw_avg / 1e6, sw_avg / 1e6, bench_samples);
                                                hw_dec.rejectBenchmark("not faster than software");
                                                recycle_frame(frame);
                                                frame = sw_frame;
                                                sw_frame = NULL;
                                            } else {
                                                LOGI("HwMjpeg self-test: hw=%.2fms sw=%.2fms over %d frames -> hardware",
                                                     hw_avg / 1e6, sw_avg / 1e6, bench_samples);
                                                hw_dec.confirmBenchmark();
                                            }
                                        }
                                    }
                                    if (sw_frame) recycle_frame(sw_frame);
                                }
                            }
                        }
                    }

                    // 2) software path / fallback
                    if (!decoded) {
                        decoded = (uvc_mjpeg2yuv_tj(frame_mjpeg, frame) == UVC_SUCCESS);
                        if (!decoded) {
                            // Non 4:2:0/4:2:2 MJPEG: decode as RGBX
                            decoded = (uvc_mjpeg2rgbx_tj(frame_mjpeg, frame) == UVC_SUCCESS);
                        }
                    }
                    long long t_dec_done = now_ns();
                    long long t_draw_done = t_dec_done;
                    if (LIKELY(decoded)) {
                        // Hand the decoded frame to the capture thread
                        // (VNC/WebRTC/screen recording) BEFORE drawing the local
                        // preview: the preview draw costs ~12 ms and used to
                        // delay every remote frame by that much. hold_frame keeps
                        // the buffer alive while the preview still reads it
                        // (capture thread's recycle_frame defers pooling).
                        hold_frame(frame);
                        addCaptureFrame(frame);
                        if (frame->frame_format == UVC_FRAME_FORMAT_YUV420 ||
                            frame->frame_format == UVC_FRAME_FORMAT_YUV422) {
                            draw_preview_yuv(frame, &mPreviewWindow);
                        } else {
                            draw_preview_one(frame, &mPreviewWindow);
                        }
                        release_held_frame();
                        t_draw_done = now_ns();
                    } else {
                        recycle_frame(frame);
                    }
                    recycle_frame(frame_mjpeg);
                    preview_stats_add(t_got - t_loop, t_dec_done - t_got,
                                      t_draw_done - t_dec_done,
                                      t_got - g_uvc_rx_ns);
                }
            }
        } else {
            // yuvyv mode
            for (; LIKELY(isRunning());) {
                frame_yuv = waitPreviewFrame();
                if (LIKELY(frame_yuv)) {
                    frame = get_frame(frame_yuv->width * frame_yuv->height * PREVIEW_PIXEL_BYTES);
//                    c_start = clock();
                    result = uvc_yuyv2rgbx(frame_yuv, frame);   // YUYV => RGBX
//                    c_end = clock();
//                    LOGI("uvc_yuyv2rgbx time: %f", (double) (c_end - c_start) / CLOCKS_PER_SEC);

                    if (LIKELY(!result)) {
                        hold_frame(frame);
                        addCaptureFrame(frame);
                        draw_preview_one(frame, &mPreviewWindow);
                        release_held_frame();
                    } else {
                        recycle_frame(frame);
                    }
                    recycle_frame(frame_yuv);
                }
            }
        }
        pthread_cond_signal(&capture_sync);
#if LOCAL_DEBUG
        LOGI("preview_thread_func:wait for all callbacks complete");
#endif
        uvc_stop_streaming(mDeviceHandle);
#if LOCAL_DEBUG
        LOGI("Streaming finished");
#endif
    } else {
        LOGE("failed start_streaming (%d)", result);
    }

    EXIT();
}

// transfer specific frame data to the Surface(ANativeWindow)
int copyToSurface(uvc_frame_t *frame, ANativeWindow **window) {
    // ENTER();
    int result = 0;
    if (LIKELY(*window)) {
        ANativeWindow_Buffer buffer;
        if (LIKELY(ANativeWindow_lock(*window, &buffer, NULL) == 0)) {

            if (frame->width >= buffer.stride) {
                memcpy(buffer.bits, frame->data,
                       buffer.width * buffer.height * PREVIEW_PIXEL_BYTES);
            } else {
                for (int i = 0; i < buffer.height; i++) {
                    memcpy((uint8_t *) buffer.bits + i * buffer.stride * PREVIEW_PIXEL_BYTES,
                           (uint8_t *) frame->data + i * buffer.width * PREVIEW_PIXEL_BYTES,
                           buffer.width * PREVIEW_PIXEL_BYTES);
                }
            }

            ANativeWindow_unlockAndPost(*window);
        } else {
            result = -1;
        }
    } else {
        result = -1;
    }
    return result; //RETURN(result, int);
}

void UVCPreview::draw_preview_one(uvc_frame_t *frame, ANativeWindow **window) {
    // ENTER();

    pthread_mutex_lock(&preview_mutex);
    {
        if (LIKELY(*window != NULL)) {
            copyToSurface(frame, window);
        }
    }
    pthread_mutex_unlock(&preview_mutex);

    //RETURN();
}

// Convert a decoded planar YUV frame (I420/I422) directly into the preview
// surface buffer (RGBA_8888 / RGBX byte order), avoiding an extra full-size
// RGBX frame and memcpy. Uses the JPEG full-range BT.601 matrix to match the
// previous TurboJPEG RGBX decode.
void UVCPreview::draw_preview_yuv(uvc_frame_t *frame, ANativeWindow **window) {
    pthread_mutex_lock(&preview_mutex);
    {
        if (LIKELY(*window != NULL)) {
            ANativeWindow_Buffer buffer;
            if (LIKELY(ANativeWindow_lock(*window, &buffer, NULL) == 0)) {
                const int width = frame->width;
                const int height = frame->height;
                const int y_stride = width;
                const int uv_stride = width / 2;
                const uint8_t *y = (const uint8_t *) frame->data;
                const bool is422 = (frame->frame_format == UVC_FRAME_FORMAT_YUV422);
                const int uv_height = is422 ? height : (height + 1) / 2;
                const uint8_t *u = y + (size_t) y_stride * height;
                const uint8_t *v = u + (size_t) uv_stride * uv_height;
                if (is422) {
                    libyuv::J422ToABGR(y, y_stride, u, uv_stride, v, uv_stride,
                                       (uint8_t *) buffer.bits,
                                       buffer.stride * PREVIEW_PIXEL_BYTES,
                                       width, height);
                } else {
                    libyuv::J420ToABGR(y, y_stride, u, uv_stride, v, uv_stride,
                                       (uint8_t *) buffer.bits,
                                       buffer.stride * PREVIEW_PIXEL_BYTES,
                                       width, height);
                }
                ANativeWindow_unlockAndPost(*window);
            }
        }
    }
    pthread_mutex_unlock(&preview_mutex);
}

// Convert a planar YUV frame to the pixel format requested via setFrameCallback().
static int convert_yuv_for_callback(uvc_frame_t *in, uvc_frame_t *out, int pixel_format) {
    switch (pixel_format) {
        case PIXEL_FORMAT_NV12:
            return uvc_yuv_to_nv12(in, out);
        case PIXEL_FORMAT_NV21:
            return uvc_yuv_to_nv21(in, out);
        case PIXEL_FORMAT_RGBX:
            return uvc_yuv_to_rgbx(in, out);
        case PIXEL_FORMAT_RGB:
            return uvc_yuv_to_rgb(in, out);
        case PIXEL_FORMAT_BGR:
            return uvc_yuv_to_bgr(in, out);
        case PIXEL_FORMAT_RGB565:
            return uvc_yuv_to_rgb565(in, out);
        case PIXEL_FORMAT_RAW:
        case PIXEL_FORMAT_YUV:
            return uvc_yuv_to_yuyv(in, out);
        default:
            return -1;
    }
}

//======================================================================
//
//======================================================================
inline const bool UVCPreview::isCapturing() const { return mIsCapturing; }

int UVCPreview::setCaptureDisplay(ANativeWindow *capture_window) {
    ENTER();
    pthread_mutex_lock(&capture_mutex);
    {
        if (isRunning() && isCapturing()) {
            mIsCapturing = false;
            if (mCaptureWindow) {
                pthread_cond_signal(&capture_sync);
                pthread_cond_wait(&capture_sync, &capture_mutex);    // wait finishing capturing
            }
        }
        if (mCaptureWindow != capture_window) {
            // release current Surface if already assigned.
            if (UNLIKELY(mCaptureWindow))
                ANativeWindow_release(mCaptureWindow);
            mCaptureWindow = capture_window;
            // if you use Surface came from MediaCodec#createInputSurface
            // you could not change window format at least when you use
            // ANativeWindow_lock / ANativeWindow_unlockAndPost
            // to write frame data to the Surface...
            // So we need check here.
            if (mCaptureWindow) {
                int32_t window_format = ANativeWindow_getFormat(mCaptureWindow);
                if ((window_format != WINDOW_FORMAT_RGB_565)
                    && (previewFormat == WINDOW_FORMAT_RGB_565)) {
                    LOGE("window format mismatch, cancelled movie capturing.");
                    ANativeWindow_release(mCaptureWindow);
                    mCaptureWindow = NULL;
                }
            }
        }
    }
    pthread_mutex_unlock(&capture_mutex);
    RETURN(0, int);
}

void UVCPreview::addCaptureFrame(uvc_frame_t *frame) {
    pthread_mutex_lock(&capture_mutex);
    if (LIKELY(isRunning())) {
        // keep only latest one
        if (captureQueu) {
            recycle_frame(captureQueu);
        }
        captureQueu = frame;
        pthread_cond_broadcast(&capture_sync);
    }
    pthread_mutex_unlock(&capture_mutex);
}

/**
 * get frame data for capturing, if not exist, block and wait
 */
uvc_frame_t *UVCPreview::waitCaptureFrame() {
    uvc_frame_t *frame = NULL;
    pthread_mutex_lock(&capture_mutex);
    {
        if (!captureQueu) {
            pthread_cond_wait(&capture_sync, &capture_mutex);
        }
        if (LIKELY(isRunning() && captureQueu)) {
            frame = captureQueu;
            captureQueu = NULL;
        }
    }
    pthread_mutex_unlock(&capture_mutex);
    return frame;
}

/**
 * clear drame data for capturing
 */
void UVCPreview::clearCaptureFrame() {
    pthread_mutex_lock(&capture_mutex);
    {
        if (captureQueu)
            recycle_frame(captureQueu);
        captureQueu = NULL;
    }
    pthread_mutex_unlock(&capture_mutex);
}

//======================================================================
/*
 * thread function
 * @param vptr_args pointer to UVCPreview instance
 */
// static
void *UVCPreview::capture_thread_func(void *vptr_args) {
    int result;

    ENTER();
    UVCPreview *preview = reinterpret_cast<UVCPreview *>(vptr_args);
    if (LIKELY(preview)) {
        JavaVM *vm = getVM();
        JNIEnv *env;
        // attach to JavaVM
        vm->AttachCurrentThread(&env, NULL);
        preview->do_capture(env);    // never return until finish previewing
        // detach from JavaVM
        vm->DetachCurrentThread();
        MARK("DetachCurrentThread");
    }
    PRE_EXIT();
    pthread_exit(NULL);
}

/**
 * the actual function for capturing
 */
void UVCPreview::do_capture(JNIEnv *env) {

    ENTER();

    clearCaptureFrame();
    callbackPixelFormatChanged();
    for (; isRunning();) {
        mIsCapturing = true;
        if (mCaptureWindow) {
            do_capture_surface(env);
        } else {
            do_capture_idle_loop(env);
        }
        pthread_cond_broadcast(&capture_sync);
    }    // end of for (; isRunning() ;)
    EXIT();
}

void UVCPreview::do_capture_idle_loop(JNIEnv *env) {
    ENTER();

    for (; isRunning() && isCapturing();) {
        do_capture_callback(env, waitCaptureFrame());
    }

    EXIT();
}

/**
 * write frame data to Surface for capturing
 */
void UVCPreview::do_capture_surface(JNIEnv *env) {
    ENTER();

    uvc_frame_t *frame = NULL;
    char *local_picture_path;

    for (; isRunning() && isCapturing();) {
        frame = waitCaptureFrame();
        if (LIKELY(frame)) {
            // frame data is always YUYV format.
            if LIKELY(isCapturing()) {
                if (LIKELY(mCaptureWindow)) {
                    copyToSurface(frame, &mCaptureWindow);
                }
            }
            do_capture_callback(env, frame);
        }
    }

    if (mCaptureWindow) {
        ANativeWindow_release(mCaptureWindow);
        mCaptureWindow = NULL;
    }

    EXIT();
}

/**
* call IFrameCallback#onFrame if needs
 */
void UVCPreview::do_capture_callback(JNIEnv *env, uvc_frame_t *frame) {
//    ENTER();

    if (LIKELY(frame)) {
        uvc_frame_t *callback_frame = frame;
        // Serialize with setFrameCallback() so mFrameCallbackObj and
        // iframecallback_fields.onFrame cannot be cleared while this thread is
        // converting a frame and about to call onFrame.
        pthread_mutex_lock(&callback_mutex);
        if (mFrameCallbackObj && iframecallback_fields.onFrame) {
            const bool is_planar_yuv =
                    (frame->frame_format == UVC_FRAME_FORMAT_YUV420 ||
                     frame->frame_format == UVC_FRAME_FORMAT_YUV422);
            long long cb_t0 = now_ns(), cb_t1 = cb_t0;
            // Planar YUV frames (produced by the MJPEG decode loop, including
            // the hardware decoder) must always go through convert_yuv_for_callback
            // for the requested callback format. mFrameCallbackFunc is only a
            // legacy helper for non-YUV (e.g. YUYV) source frames and is NULL
            // for PIXEL_FORMAT_RGBX; gating on it alone dropped the YUV->RGBX
            // conversion VNC relies on and passed an NV12-sized buffer instead.
            if (is_planar_yuv || mFrameCallbackFunc) {
                // Calculate required buffer size based on actual frame dimensions
                // Must match the calculation in ConvertHelper.cpp
                size_t requiredBytes = callbackPixelBytes;
                switch (mPixelFormat) {
                    case PIXEL_FORMAT_NV12:
                    case PIXEL_FORMAT_NV21:
                        // Y plane + UV/VU plane with 16-byte aligned stride to match ConvertHelper.cpp
                        {
                            size_t y_stride = (frame->width + 15) & ~15;
                            size_t uv_height = (frame->height + 1) / 2;
                            requiredBytes = y_stride * frame->height + y_stride * uv_height;
                        }
                        break;
                    case PIXEL_FORMAT_RGB:
                    case PIXEL_FORMAT_BGR:
                        requiredBytes = frame->width * frame->height * 3;
                        break;
                    case PIXEL_FORMAT_RGBX:
                        requiredBytes = frame->width * frame->height * 4;
                        break;
                    case PIXEL_FORMAT_RGB565:
                    case PIXEL_FORMAT_RAW:
                    case PIXEL_FORMAT_YUV:
                        requiredBytes = frame->width * frame->height * 2;
                        break;
                }
                callback_frame = get_frame(requiredBytes);
                if (LIKELY(callback_frame)) {
                    int b;
                    if (is_planar_yuv) {
                        b = convert_yuv_for_callback(frame, callback_frame, mPixelFormat);
                    } else {
                        b = mFrameCallbackFunc(frame, callback_frame);
                    }
                    recycle_frame(frame);
                    cb_t1 = now_ns();
                    if (UNLIKELY(b)) {
                        LOGW("failed to convert for callback frame");
                        goto SKIP;
                    }
                } else {
                    LOGW("failed to allocate for callback frame");
                    callback_frame = frame;
                    goto SKIP;
                }
            }
            {
                jobject buf = env->NewDirectByteBuffer(callback_frame->data, callback_frame->data_bytes);
                env->CallVoidMethod(mFrameCallbackObj, iframecallback_fields.onFrame, buf);
                env->ExceptionClear();
                env->DeleteLocalRef(buf);
                long long cb_t2 = now_ns();
                callback_stats_add(cb_t1 - cb_t0, cb_t2 - cb_t1);
            }
        }
        SKIP:
        recycle_frame(callback_frame);
        pthread_mutex_unlock(&callback_mutex);
    }
//    EXIT();
}
