#include "HwMjpegDecoder.h"

#include <media/NdkMediaCodec.h>
#include <media/NdkMediaFormat.h>
#include <dlfcn.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <stdio.h>
#include <libyuv.h>

// Vendor fallback: MpiJpegDecoder::OutputFrame_t from libhwjpeg.so.
// Layout recovered from the vendor library's disassembly; field offsets are
// ABI-fixed for this vendor binary.
struct VendorOutFrame {
    uint32_t format;      // 0x00: MppFrameFormat (0 = NV12)
    uint32_t hor_stride;  // 0x04
    uint32_t ver_stride;  // 0x08
    uint32_t width;       // 0x0c
    uint32_t height;      // 0x10
    uint32_t err;         // 0x14
    uint32_t size;        // 0x18
    uint32_t rsv0;        // 0x1c
    void *data;           // 0x20
    int32_t fd;           // 0x28
    uint32_t rsv1;        // 0x2c
    void *mpp_frame;      // 0x30
    uint64_t rsv2;        // 0x38
};

typedef void (*vendor_ctor_t)(void *);
typedef void (*vendor_dtor_t)(void *);
typedef int (*vendor_prepare_t)(void *);
typedef int (*vendor_decode_t)(void *, char *, size_t, VendorOutFrame *);
typedef void (*vendor_deinit_t)(void *, VendorOutFrame *);
typedef void (*vendor_flush_t)(void *);

// MediaCodec color formats (frameworks/native/include/ui/GraphicBuffer.h)
enum {
    HW_CF_YUV420_PLANAR = 19,            // I420
    HW_CF_YUV420_SEMIPLANAR = 21,        // NV12
    HW_CF_YUV420_FLEXIBLE = 0x7F420888,
    HW_CF_YV12 = 842094169,
};

struct HwMjpegDecoder::Impl {
    AMediaCodec *codec;
    bool started;
    bool formatKnown;
    char name[128];
    int decW, decH;
    int stride;
    int sliceHeight;
    int colorFormat;
    // vendor backend state (backend: 0 = none, 1 = MediaCodec, 2 = libhwjpeg)
    int backend;
    void *vlib;
    void *vobj;
    vendor_ctor_t vctor;
    vendor_dtor_t vdtor;
    vendor_prepare_t vprepare;
    vendor_decode_t vdecode;
    vendor_deinit_t vdeinit;
    vendor_flush_t vflush;

    Impl()
            : codec(NULL), started(false), formatKnown(false), decW(0), decH(0),
              stride(0), sliceHeight(0), colorFormat(0), backend(0), vlib(NULL),
              vobj(NULL), vctor(NULL), vdtor(NULL), vprepare(NULL),
              vdecode(NULL), vdeinit(NULL), vflush(NULL) {
        name[0] = '\0';
    }
};

static inline long long hw_now_us() {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long long) ts.tv_sec * 1000000LL + ts.tv_nsec / 1000;
}

// Parse width/height from the JPEG SOF marker without decoding.
static bool parse_jpeg_size(const uint8_t *d, size_t n, int *w, int *h) {
    if (n < 4 || d[0] != 0xFF || d[1] != 0xD8) return false;
    size_t i = 2;
    while (i + 3 < n) {
        if (d[i] != 0xFF) {
            i++;
            continue;
        }
        const uint8_t m = d[i + 1];
        if (m == 0xFF) {
            i++;
            continue;
        }
        if (m == 0xD8 || m == 0x01 || (m >= 0xD0 && m <= 0xD7)) {
            i += 2;
            continue;
        }
        if (m == 0xD9 || m == 0xDA) return false; // EOI / SOS before SOF
        if (i + 4 > n) return false;
        const int len = (d[i + 2] << 8) | d[i + 3];
        if (len < 2) return false;
        const bool isSof = (m >= 0xC0 && m <= 0xC3) || (m >= 0xC5 && m <= 0xC7) ||
                           (m >= 0xC9 && m <= 0xCB) || (m >= 0xCD && m <= 0xCF);
        if (isSof) {
            if (i + 9 > n) return false;
            *h = (d[i + 5] << 8) | d[i + 6];
            *w = (d[i + 7] << 8) | d[i + 8];
            return *w > 0 && *h > 0;
        }
        i += 2 + (size_t) len;
    }
    return false;
}

// AMediaCodec_getName is API 28+; resolve it dynamically so the library still
// loads on older releases (minSdk 24).
typedef media_status_t (*codec_get_name_t)(AMediaCodec *, char **);
typedef void (*codec_release_name_t)(AMediaCodec *, char *);

static codec_get_name_t get_codec_get_name() {
    static codec_get_name_t fn = NULL;
    static bool resolved = false;
    if (!resolved) {
        resolved = true;
        fn = (codec_get_name_t) dlsym(RTLD_DEFAULT, "AMediaCodec_getName");
    }
    return fn;
}

static codec_release_name_t get_codec_release_name() {
    static codec_release_name_t fn = NULL;
    static bool resolved = false;
    if (!resolved) {
        resolved = true;
        fn = (codec_release_name_t) dlsym(RTLD_DEFAULT, "AMediaCodec_releaseName");
    }
    return fn;
}

static bool is_software_codec_name(const char *name) {
    if (!name) return false;
    return strncmp(name, "OMX.google.", 11) == 0 ||
           strncmp(name, "c2.android.", 11) == 0 ||
           strncmp(name, "c2.google.", 10) == 0;
}

// Convert a MediaCodec output buffer (YUV420 in the decoder's padded layout)
// into a packed I420 frame: Y plane (+U+V), stride == width.
static int copy_output_to_i420(const uint8_t *src, size_t srcSize,
                               int w, int h, int stride, int sliceH,
                               int colorFormat, uint8_t *dst) {
    if (srcSize == 0) return -1;
    if (stride < w) stride = w;
    if (sliceH < h) sliceH = h;
    if ((stride & 1) || (sliceH & 1) || (w & 1) || (h & 1)) return -2;

    const int cw = w / 2;
    const int ch = h / 2;
    uint8_t *dy = dst;
    uint8_t *du = dy + (size_t) w * h;
    uint8_t *dv = du + (size_t) cw * ch;
    const size_t yPlane = (size_t) stride * sliceH;
    const size_t cPlane = (size_t) (stride / 2) * (sliceH / 2);

    switch (colorFormat) {
        case HW_CF_YUV420_PLANAR: // I420
            if (srcSize < yPlane + cPlane * 2) return -3;
            return libyuv::I420Copy(src, stride,
                                    src + yPlane, stride / 2,
                                    src + yPlane + cPlane, stride / 2,
                                    dy, w, du, cw, dv, cw, w, h) == 0 ? 0 : -4;
        case HW_CF_YV12: // YV12 (U/V swapped)
            if (srcSize < yPlane + cPlane * 2) return -3;
            return libyuv::I420Copy(src, stride,
                                    src + yPlane + cPlane, stride / 2,
                                    src + yPlane, stride / 2,
                                    dy, w, du, cw, dv, cw, w, h) == 0 ? 0 : -4;
        case HW_CF_YUV420_SEMIPLANAR: // NV12
        case HW_CF_YUV420_FLEXIBLE:
            if (srcSize < yPlane + cPlane * 2) return -3;
            return libyuv::NV12ToI420(src, stride,
                                      src + yPlane, stride,
                                      dy, w, du, cw, dv, cw, w, h) == 0 ? 0 : -4;
        default:
            return -5;
    }
}

HwMjpegDecoder::HwMjpegDecoder()
        : mImpl(new Impl()), mDisabled(false), mActive(false),
          mNeedsBenchmark(false), mFailures(0), mDecodedFrames(0) {}

HwMjpegDecoder::~HwMjpegDecoder() {
    releaseCodec();
    releaseVendor();
    delete mImpl;
    mImpl = NULL;
}

const char *HwMjpegDecoder::name() const {
    if (!mImpl || mImpl->name[0] == '\0') return "(none)";
    return mImpl->name;
}

void HwMjpegDecoder::releaseCodec() {
    if (!mImpl || !mImpl->codec) return;
    if (mImpl->started) {
        AMediaCodec_stop(mImpl->codec);
    }
    AMediaCodec_delete(mImpl->codec);
    mImpl->codec = NULL;
    mImpl->started = false;
    mImpl->formatKnown = false;
}

void HwMjpegDecoder::releaseVendor() {
    Impl *s = mImpl;
    if (!s) return;
    if (s->vobj && s->vdtor) {
        s->vdtor(s->vobj);
    }
    if (s->vobj) free(s->vobj);
    if (s->vlib) dlclose(s->vlib);
    s->vobj = NULL;
    s->vlib = NULL;
    s->vctor = NULL;
    s->vdtor = NULL;
    s->vprepare = NULL;
    s->vdecode = NULL;
    s->vdeinit = NULL;
    s->vflush = NULL;
}

void HwMjpegDecoder::disable(const char *reason) {
    if (mDisabled) return;
    mDisabled = true;
    mActive = false;
    mNeedsBenchmark = false;
    LOGI("HwMjpeg: disabled (%s): codec=%s", reason ? reason : "?", name());
    releaseCodec();
    releaseVendor();
    mImpl->backend = 0;
}

int HwMjpegDecoder::configure(uvc_frame_t *in) {
    mImpl->started = false;
    mImpl->backend = 0;
    if (configureMediaCodec(in) == 0) {
        mImpl->backend = 1;
        return 0;
    }
    if (configureVendor(in) == 0) {
        mImpl->backend = 2;
        return 0;
    }
    return -1;
}

int HwMjpegDecoder::configureMediaCodec(uvc_frame_t *in) {
    Impl *s = mImpl;
    int w = 0, h = 0;
    if (!parse_jpeg_size((const uint8_t *) in->data, in->data_bytes, &w, &h)) {
        w = (int) in->width;
        h = (int) in->height;
    }
    if (w <= 0 || h <= 0 || (w & 1) || (h & 1)) {
        LOGW("HwMjpeg: bad dimensions %dx%d", w, h);
        return -1;
    }

    AMediaCodec *codec = AMediaCodec_createDecoderByType("video/mjpeg");
    if (!codec) {
        LOGI("HwMjpeg: no video/mjpeg decoder on this device");
        return -1;
    }

    codec_get_name_t getName = get_codec_get_name();
    codec_release_name_t releaseName = get_codec_release_name();
    if (getName && releaseName) {
        char *cname = NULL;
        if (getName(codec, &cname) == AMEDIA_OK && cname) {
            snprintf(s->name, sizeof(s->name), "%s", cname);
            releaseName(codec, cname);
            if (is_software_codec_name(s->name)) {
                LOGI("HwMjpeg: decoder %s is a software component, skipping",
                     s->name);
                AMediaCodec_delete(codec);
                return -1;
            }
        }
    }

    LOGI("HwMjpeg: probing hardware decoder %s (%dx%d)", name(), w, h);
    AMediaFormat *fmt = AMediaFormat_new();
    AMediaFormat_setString(fmt, "mime", "video/mjpeg");
    AMediaFormat_setInt32(fmt, "width", w);
    AMediaFormat_setInt32(fmt, "height", h);
    int maxInput = (int) in->data_bytes;
    if (maxInput < (1 << 20)) maxInput = 1 << 20;
    AMediaFormat_setInt32(fmt, "max-input-size", maxInput);

    media_status_t st = AMediaCodec_configure(codec, fmt, NULL, NULL, 0);
    AMediaFormat_delete(fmt);
    if (st != AMEDIA_OK) {
        LOGW("HwMjpeg: configure failed: %d", (int) st);
        AMediaCodec_delete(codec);
        return -1;
    }
    st = AMediaCodec_start(codec);
    if (st != AMEDIA_OK) {
        LOGW("HwMjpeg: start failed: %d", (int) st);
        AMediaCodec_stop(codec);
        AMediaCodec_delete(codec);
        return -1;
    }

    s->codec = codec;
    s->started = true;
    s->formatKnown = false;
    s->decW = w;
    s->decH = h;
    s->stride = w;
    s->sliceHeight = h;
    s->colorFormat = HW_CF_YUV420_PLANAR;
    return 0;
}

int HwMjpegDecoder::configureVendor(uvc_frame_t *in) {
    Impl *s = mImpl;
    int w = 0, h = 0;
    if (!parse_jpeg_size((const uint8_t *) in->data, in->data_bytes, &w, &h)) {
        w = (int) in->width;
        h = (int) in->height;
    }
    if (w <= 0 || h <= 0 || (w & 1) || (h & 1)) {
        LOGW("HwMjpeg: bad dimensions %dx%d", w, h);
        return -1;
    }

    // The app process runs in the restricted "classloader-namespace" which
    // cannot access /vendor. The vendor stack (libhwjpeg + libmpp + small
    // stubs for librga/libutils, plus libc++) is therefore packaged in the
    // APK's jniLibs so it resolves from the app's own native library path.
    // Direct /vendor paths are kept as a fallback for system/privileged
    // builds where the default namespace can reach them.
    releaseVendor();
    const char *paths[] = {
            "libhwjpeg.so",
            "/vendor/lib64/libhwjpeg.so",
            "/vendor/lib/libhwjpeg.so",
    };
    void *lib = NULL;
    for (size_t i = 0; i < sizeof(paths) / sizeof(paths[0]) && !lib; i++) {
        dlerror();
        lib = dlopen(paths[i], RTLD_NOW | RTLD_GLOBAL);
        if (!lib) {
            const char *e = dlerror();
            LOGI("HwMjpeg: dlopen(%s) failed: %s", paths[i], e ? e : "?");
        }
    }
    if (!lib) {
        LOGI("HwMjpeg: vendor libhwjpeg unavailable");
        return -1;
    }

    vendor_ctor_t ctor = reinterpret_cast<vendor_ctor_t>(dlsym(lib, "_ZN14MpiJpegDecoderC1Ev"));
    vendor_dtor_t dtor = reinterpret_cast<vendor_dtor_t>(dlsym(lib, "_ZN14MpiJpegDecoderD1Ev"));
    vendor_prepare_t prepare = reinterpret_cast<vendor_prepare_t>(dlsym(lib, "_ZN14MpiJpegDecoder14prepareDecoderEv"));
    vendor_decode_t decode = reinterpret_cast<vendor_decode_t>(dlsym(lib, "_ZN14MpiJpegDecoder12decodePacketEPcmPNS_13OutputFrame_tE"));
    vendor_deinit_t deinit = reinterpret_cast<vendor_deinit_t>(dlsym(lib, "_ZN14MpiJpegDecoder17deinitOutputFrameEPNS_13OutputFrame_tE"));
    vendor_flush_t flush = reinterpret_cast<vendor_flush_t>(dlsym(lib, "_ZN14MpiJpegDecoder11flushBufferEv"));
    if (!ctor || !dtor || !prepare || !decode || !deinit) {
        LOGI("HwMjpeg: vendor decoder symbols missing");
        dlclose(lib);
        return -1;
    }

    void *obj = calloc(1, 0x400);
    if (!obj) {
        dlclose(lib);
        return -1;
    }
    ctor(obj);
    if (!prepare(obj)) {
        LOGW("HwMjpeg: vendor decoder prepare failed");
        dtor(obj);
        free(obj);
        dlclose(lib);
        return -1;
    }

    LOGI("HwMjpeg: probing vendor decoder (libhwjpeg MpiJpegDecoder, %dx%d)", w, h);
    s->vlib = lib;
    s->vobj = obj;
    s->vctor = ctor;
    s->vdtor = dtor;
    s->vprepare = prepare;
    s->vdecode = decode;
    s->vdeinit = deinit;
    s->vflush = flush;
    snprintf(s->name, sizeof(s->name), "vendor.hwjpeg(MpiJpegDecoder)");
    s->decW = w;
    s->decH = h;
    s->started = true;
    return 0;
}


// Minimal declarations for the vendor librga im2d C API. Layout of
// rga_buffer_t (0x58 bytes) and the argument order of the wrap helpers were
// recovered from the vendor librga.so binary.
struct VendorRgaBuffer {
    uint64_t w[11];
};
typedef VendorRgaBuffer (*rga_wrap_fd_t)(int fd, int width, int height,
                                         int wstride, int hstride, int format);
typedef VendorRgaBuffer (*rga_wrap_va_t)(void *addr, int width, int height,
                                         int wstride, int hstride, int format);
typedef int (*rga_cvt_t)(VendorRgaBuffer src, VendorRgaBuffer dst,
                         int sfmt, int dfmt, int color_space, int sync);

static rga_wrap_fd_t g_rga_wrap_fd = NULL;
static rga_wrap_va_t g_rga_wrap_va = NULL;
static rga_cvt_t g_rga_cvt = NULL;
static bool g_rga_tried = false;

static bool ensure_rga() {
    if (g_rga_tried) return g_rga_cvt != NULL;
    g_rga_tried = true;
    void *h = dlopen("librga.so", RTLD_NOW | RTLD_GLOBAL);
    if (!h) {
        LOGI("HwMjpeg: dlopen(librga.so) failed: %s", dlerror());
        return false;
    }
    g_rga_wrap_fd = (rga_wrap_fd_t) dlsym(h, "wrapbuffer_fd_t");
    g_rga_wrap_va = (rga_wrap_va_t) dlsym(h, "wrapbuffer_virtualaddr_t");
    g_rga_cvt = (rga_cvt_t) dlsym(h, "imcvtcolor_t");
    LOGI("HwMjpeg: rga symbols fd=%p va=%p cvt=%p",
         (void *) g_rga_wrap_fd, (void *) g_rga_wrap_va, (void *) g_rga_cvt);
    if (!g_rga_wrap_fd || !g_rga_wrap_va || !g_rga_cvt) return false;
    return true;
}

int HwMjpegDecoder::processVendorOne(uvc_frame_t *in, uvc_frame_t *out) {
    Impl *s = mImpl;
    if (!s->vobj || !s->vdecode) return -1;
    VendorOutFrame vf;
    memset(&vf, 0, sizeof(vf));
    vf.format = 0; // NV12
    if (!s->vdecode(s->vobj, (char *) in->data, in->data_bytes, &vf)) {
        return -2;
    }
    int ret = 0;
    const int w = (int) vf.width, h = (int) vf.height;
    const int hs = (int) vf.hor_stride, vs = (int) vf.ver_stride;
    if (!vf.data || vf.format != 0) {
        LOGW("HwMjpeg: vendor unsupported output fmt=%u data=%p", vf.format, vf.data);
        ret = -3;
    } else if (w <= 0 || h <= 0 || (w & 1) || (h & 1) || hs < w || vs < h) {
        LOGW("HwMjpeg: vendor bad geometry %dx%d stride=%d/%d", w, h, hs, vs);
        ret = -4;
    } else {
        const int cw = w / 2, ch = h / 2;
        bool converted = false;
        if (vf.fd >= 0 && ensure_rga()) {
            // MPP output is an uncached DMA-BUF: CPU reads from it are very
            // slow (~100 MB/s). Let RGA convert NV12 -> I420 in hardware.
            // Note: imcvtcolor_t returns 1 (IM_STATUS_SUCCESS) on success.
            VendorRgaBuffer rsrc = g_rga_wrap_fd(vf.fd, w, h, hs, vs, 0x0a00);
            VendorRgaBuffer rdst = g_rga_wrap_va(out->data, w, h, w, h, 0x0b00);
            int rr = g_rga_cvt(rsrc, rdst, 0x0a00, 0x0b00, 0, 1);
            if (rr == 0 || rr == 1) {
                converted = true;
            } else {
                LOGW("HwMjpeg: rga convert failed ret=%d", rr);
            }
        }
        if (!converted) {
            // Fallback: CPU conversion (slow on uncached DMA-BUF memory).
            uint8_t *dst = (uint8_t *) out->data;
            uint8_t *du = dst + (size_t) w * h;
            uint8_t *dv = du + (size_t) cw * ch;
            const uint8_t *y = (const uint8_t *) vf.data;
            const uint8_t *uv = y + (size_t) hs * vs; // NV12: Y plane then interleaved UV
            if (libyuv::NV12ToI420(y, hs, uv, hs, dst, w, du, cw, dv, cw, w, h) != 0) {
                ret = -5;
            } else {
                converted = true;
            }
        }
        if (converted) {
            s->decW = w;
            s->decH = h;
        }
    }
    if (s->vdeinit) s->vdeinit(s->vobj, &vf);
    return ret;
}

void HwMjpegDecoder::readOutputFormat() {
    Impl *s = mImpl;
    AMediaFormat *of = AMediaCodec_getOutputFormat(s->codec);
    if (of) {
        int32_t v = 0;
        if (AMediaFormat_getInt32(of, "width", &v)) s->decW = v;
        if (AMediaFormat_getInt32(of, "height", &v)) s->decH = v;
        if (AMediaFormat_getInt32(of, "stride", &v)) s->stride = v;
        if (AMediaFormat_getInt32(of, "slice-height", &v)) s->sliceHeight = v;
        if (AMediaFormat_getInt32(of, "color-format", &v)) s->colorFormat = v;
        const char *str = AMediaFormat_toString(of);
        LOGI("HwMjpeg: output format %dx%d stride=%d slice=%d color=%d [%s]",
             s->decW, s->decH, s->stride, s->sliceHeight, s->colorFormat,
             str ? str : "?");
        AMediaFormat_delete(of);
    }
    s->formatKnown = true;
}

int HwMjpegDecoder::processOne(uvc_frame_t *in, uvc_frame_t *out, long long timeoutUs) {
    Impl *s = mImpl;
    if (!s->codec || !s->started) return -1;

    const long long inputWait = timeoutUs < 2000 ? timeoutUs : 2000;
    ssize_t iidx = AMediaCodec_dequeueInputBuffer(s->codec, inputWait);
    if (iidx < 0) {
        return -2;
    }
    size_t isize = 0;
    uint8_t *ibuf = AMediaCodec_getInputBuffer(s->codec, (size_t) iidx, &isize);
    if (!ibuf || in->data_bytes > isize) {
        AMediaCodec_queueInputBuffer(s->codec, (size_t) iidx, 0, 0, 0, 0);
        LOGW("HwMjpeg: input buffer too small (need %zu have %zu)",
             (size_t) in->data_bytes, isize);
        return -3;
    }
    memcpy(ibuf, in->data, in->data_bytes);
    if (AMediaCodec_queueInputBuffer(s->codec, (size_t) iidx, 0, in->data_bytes,
                                     hw_now_us(), 0) != AMEDIA_OK) {
        return -4;
    }

    const long long deadline = hw_now_us() + timeoutUs;
    for (;;) {
        long long left = deadline - hw_now_us();
        if (left < 0) left = 0;
        AMediaCodecBufferInfo info;
        memset(&info, 0, sizeof(info));
        ssize_t oidx = AMediaCodec_dequeueOutputBuffer(s->codec, &info, left);
        if (oidx >= 0) {
            int ret = -5;
            const bool eos = (info.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM) != 0;
            if (info.size > 0 && !eos) {
                size_t osize = 0;
                uint8_t *obuf = AMediaCodec_getOutputBuffer(s->codec, (size_t) oidx, &osize);
                if (obuf) {
                    const size_t offset = (size_t) info.offset;
                    const size_t avail = offset < osize ? osize - offset : 0;
                    size_t use = (size_t) info.size;
                    if (use > avail) use = avail;
                    if ((int) s->decW != (int) in->width ||
                        (int) s->decH != (int) in->height) {
                        LOGW("HwMjpeg: size mismatch %dx%d vs frame %dx%d",
                             s->decW, s->decH, in->width, in->height);
                        ret = -6;
                    } else {
                        ret = copy_output_to_i420(obuf + offset, use,
                                                  s->decW, s->decH, s->stride,
                                                  s->sliceHeight, s->colorFormat,
                                                  (uint8_t *) out->data);
                        if (ret != 0) {
                            LOGW("HwMjpeg: convert failed ret=%d color=%d stride=%d slice=%d size=%zu",
                                 ret, s->colorFormat, s->stride, s->sliceHeight, use);
                        }
                    }
                }
            }
            AMediaCodec_releaseOutputBuffer(s->codec, (size_t) oidx, false);
            if (eos) return -7;
            if (info.size <= 0) {
                if (hw_now_us() >= deadline) return -8;
                continue;
            }
            return ret;
        } else if (oidx == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED) {
            readOutputFormat();
            continue;
        } else if (oidx == AMEDIACODEC_INFO_OUTPUT_BUFFERS_CHANGED) {
            continue;
        } else if (oidx == AMEDIACODEC_INFO_TRY_AGAIN_LATER) {
            if (hw_now_us() >= deadline) return -8;
            continue;
        } else {
            return -9;
        }
    }
}

int HwMjpegDecoder::decode(uvc_frame_t *in, uvc_frame_t *out) {
    if (mDisabled || !mImpl || !in || !out) return -1;
    if (in->frame_format != UVC_FRAME_FORMAT_MJPEG || !in->data || in->data_bytes < 4)
        return -1;
    Impl *s = mImpl;
    const bool firstFrame = !s->started;
    if (firstFrame) {
        if (configure(in) != 0) {
            disable("no usable hardware decoder");
            return -1;
        }
    }
    // The first frame includes codec startup/buffer allocation; allow more time.
    const long long timeoutUs = firstFrame ? 300000 : 15000;
    const int dr = (s->backend == 2) ? processVendorOne(in, out)
                                     : processOne(in, out, timeoutUs);
    if (dr != 0) {
        if (++mFailures >= 5) {
            disable("repeated decode failures");
        }
        return -1;
    }
    mFailures = 0;
    out->width = (size_t) s->decW;
    out->height = (size_t) s->decH;
    out->frame_format = UVC_FRAME_FORMAT_YUV420;
    out->step = in->width;
    out->data_bytes = (size_t) s->decW * s->decH * 3 / 2;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->capture_time_finished = in->capture_time_finished;
    out->source = in->source;
    if (mDecodedFrames++ == 5) {
        // Ask for the benchmark only after a few warm-up frames; the first
        // frames include buffer allocation and decoder startup costs.
        mNeedsBenchmark = true;
    }
    return 0;
}

void HwMjpegDecoder::confirmBenchmark() {
    mNeedsBenchmark = false;
    mActive = true;
    LOGI("HwMjpeg: enabled hardware decode (%s)", name());
}

void HwMjpegDecoder::rejectBenchmark(const char *reason) {
    mNeedsBenchmark = false;
    disable(reason ? reason : "rejected by self-test");
}
