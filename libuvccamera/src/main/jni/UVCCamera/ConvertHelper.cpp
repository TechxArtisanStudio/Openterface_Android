#include "ConvertHelper.h"
#include <stdlib.h>

#define THROW(action, message) { \
  LOGI("ERROR in line %d while %s:\n%s\n", __LINE__, action, message); \
  retval = -1;  goto fail; \
}

#define THROW_TJ(action)  THROW(action, tjGetErrorStr2(tjInstance))

#define THROW_UNIX(action)  THROW(action, strerror(errno))

#define WARN_TJ(action)  { \
  LOGW("ERROR in line %d while %s:\n%s\n", __LINE__, action, tjGetErrorStr2(tjInstance)); \
}

#define DEBUG_TJ(action)  { \
  LOGD("ERROR in line %d while %s:\n%s\n", __LINE__, action, tjGetErrorStr2(tjInstance)); \
}

const char *subsampName[TJ_NUMSAMP] = {
        "4:4:4", "4:2:2", "4:2:0", "Grayscale", "4:4:0", "4:1:1"
};

const char *colorspaceName[TJ_NUMCS] = {
        "RGB", "YCbCr", "GRAY", "CMYK", "YCCK"
};

// Reuse a TurboJPEG decompressor handle per thread. tjInitDecompress allocates
// scratch buffers that used to be created and freed on every frame; keeping
// the handle warm removes that per-frame overhead.
// FASTATDCT/FASTUPSAMPLE trade a negligible amount of precision for faster
// Huffman/IDCT/chroma upsampling at 1080p30.
static thread_local tjhandle tl_tjDecompress = NULL;

static inline tjhandle get_tj_decompress() {
    if (tl_tjDecompress == NULL) {
        tl_tjDecompress = tjInitDecompress();
    }
    return tl_tjDecompress;
}

#define TJ_FAST_FLAGS (TJFLAG_FASTDCT | TJFLAG_FASTUPSAMPLE)

int convert_mjpeg_to_rgbx_tj(void *in, int inSize, void *out, int width, int height) {
    int retval = UVC_SUCCESS;
    int flags = TJ_FAST_FLAGS;
    int pixelFormat = TJPF_RGBX;
    tjhandle tjInstance = get_tj_decompress();
    int inSubsamp, inColorspace;
    int _width, _height;
    const unsigned char *jpegBuf = (const unsigned char *) (in);
    unsigned char *dstBuf = (unsigned char *) (out);

    if (tjInstance == NULL) {
        LOGW("Could not initialize TurboJPEG decompressor");
        return UVC_ERROR_INVALID_PARAM;
    }

    if (tjDecompressHeader3(tjInstance, jpegBuf, inSize, &_width, &_height,
                            &inSubsamp, &inColorspace) < 0) {
        DEBUG_TJ("reading JPEG header failed");
        retval = UVC_ERROR_INVALID_PARAM;
        goto fail;
    }

    if (_width != width || _height != height) {
        DEBUG_TJ("reading JPEG header error size");
        retval = UVC_ERROR_INVALID_PARAM;
        goto fail;
    }

    if (tjDecompress2(tjInstance, jpegBuf, inSize, dstBuf, width, 0,
                      height, pixelFormat, flags) < 0) {
        DEBUG_TJ("decompressing JPEG image");
        retval = UVC_ERROR_INVALID_PARAM;
        goto fail;
    }
    return retval;

    fail:
    return retval;
}

// Decode MJPEG straight to planar YUV (skipping YCbCr->RGB). Supports the
// subsampling used by MJPEG UVC cameras (4:2:2 on this hardware, 4:2:0 on
// others). Returns non-zero for anything else so callers fall back to RGBX.
static int convert_mjpeg_to_yuv_tj(void *in, int inSize, void *out, int width, int height,
                                   bool *is422, size_t *out_size) {
    tjhandle tjInstance = get_tj_decompress();
    if (tjInstance == NULL) return UVC_ERROR_INVALID_PARAM;
    if (width & 1) return UVC_ERROR_INVALID_PARAM;

    const unsigned char *jpegBuf = (const unsigned char *) in;
    int inSubsamp, inColorspace, _width, _height;
    if (tjDecompressHeader3(tjInstance, jpegBuf, inSize, &_width, &_height,
                            &inSubsamp, &inColorspace) < 0) {
        DEBUG_TJ("reading JPEG header failed (yuv)");
        return UVC_ERROR_INVALID_PARAM;
    }
    {
        static int logged_subsamp = 0;
        if (!logged_subsamp) {
            logged_subsamp = 1;
            LOGI("MJPEG decode: subsamp=%d colorspace=%d size=%dx%d", inSubsamp, inColorspace, _width, _height);
        }
    }
    if (_width != width || _height != height) return UVC_ERROR_INVALID_PARAM;
    if (inSubsamp != TJSAMP_420 && inSubsamp != TJSAMP_422) return UVC_ERROR_INVALID_PARAM;
    if (inSubsamp == TJSAMP_420 && (height & 1)) return UVC_ERROR_INVALID_PARAM;

    const int y_stride = width;
    const int uv_stride = width / 2;
    const int uv_height = (inSubsamp == TJSAMP_420) ? height / 2 : height;
    unsigned char *base = (unsigned char *) out;
    unsigned char *planes[3] = {
            base,
            base + (size_t) y_stride * height,
            base + (size_t) y_stride * height + (size_t) uv_stride * uv_height
    };
    int strides[3] = { y_stride, uv_stride, uv_stride };

    if (tjDecompressToYUVPlanes(tjInstance, jpegBuf, inSize, planes, width,
                                strides, height, TJ_FAST_FLAGS) < 0) {
        DEBUG_TJ("decompressing JPEG to YUV failed");
        return UVC_ERROR_INVALID_PARAM;
    }
    *is422 = (inSubsamp == TJSAMP_422);
    *out_size = (size_t) y_stride * height + (size_t) uv_stride * uv_height * 2;
    return UVC_SUCCESS;
}

/** @brief Convert an MJPEG frame to planar YUV (I420 or I422)
 * @ingroup frame
 */
int uvc_mjpeg2yuv_tj(uvc_frame_t *in, uvc_frame_t *out) {
    if (in->frame_format != UVC_FRAME_FORMAT_MJPEG)
        return UVC_ERROR_INVALID_PARAM;
    if ((in->width & 1) || (in->height & 1))
        return UVC_ERROR_INVALID_PARAM;

    const size_t y_stride = in->width;
    // Max YUV size for either 4:2:0 or 4:2:2 is 2 * width * height.
    const size_t max_size = (size_t) in->width * in->height * 2;
    if (uvc_ensure_frame_size(out, max_size) < 0)
        return UVC_ERROR_NO_MEM;

    bool is422 = false;
    size_t used = max_size;
    int ret = convert_mjpeg_to_yuv_tj(in->data, in->data_bytes, out->data,
                                      in->width, in->height, &is422, &used);
    if (ret != UVC_SUCCESS) return ret;

    out->data_bytes = used;
    out->width = in->width;
    out->height = in->height;
    out->frame_format = is422 ? UVC_FRAME_FORMAT_YUV422 : UVC_FRAME_FORMAT_YUV420;
    out->step = y_stride;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->capture_time_finished = in->capture_time_finished;
    out->source = in->source;
    return UVC_SUCCESS;
}

struct YuvPlanes {
    uint8_t *y, *u, *v;
    int y_stride, uv_stride, uv_height;
    bool is422;
};

static inline bool get_yuv_planes(const uvc_frame_t *f, YuvPlanes &p) {
    if (f->frame_format != UVC_FRAME_FORMAT_YUV420 &&
        f->frame_format != UVC_FRAME_FORMAT_YUV422)
        return false;
    p.is422 = (f->frame_format == UVC_FRAME_FORMAT_YUV422);
    p.y_stride = (int) f->width;
    p.uv_stride = (int) f->width / 2;
    p.uv_height = p.is422 ? (int) f->height : ((int) f->height + 1) / 2;
    p.y = (uint8_t *) f->data;
    p.u = p.y + (size_t) p.y_stride * f->height;
    p.v = p.u + (size_t) p.uv_stride * p.uv_height;
    return true;
}

// Return I420 planes for the input. For I420 input these point directly into
// the frame; for I422 input the chroma rows are averaged into a thread-local
// scratch buffer first.
static bool get_i420_planes(const uvc_frame_t *in, const YuvPlanes &p,
                            const uint8_t *&y, const uint8_t *&u, const uint8_t *&v,
                            int &ys, int &uvs) {
    ys = p.y_stride;
    if (!p.is422) {
        y = p.y; u = p.u; v = p.v; uvs = p.uv_stride;
        return true;
    }
    static thread_local uint8_t *scratch = NULL;
    static thread_local size_t scratch_cap = 0;
    const int width = (int) in->width;
    const int height = (int) in->height;
    const int uv_h = (height + 1) / 2;
    const size_t need = (size_t) width * height + (size_t) (width / 2) * uv_h * 2;
    if (scratch_cap < need) {
        uint8_t *p = (uint8_t *) realloc(scratch, need);
        if (!p) return false;
        scratch = p;
        scratch_cap = need;
    }
    uint8_t *dst_y = scratch;
    uint8_t *dst_u = dst_y + (size_t) width * height;
    uint8_t *dst_v = dst_u + (size_t) (width / 2) * uv_h;
    libyuv::I422ToI420(p.y, p.y_stride, p.u, p.uv_stride, p.v, p.uv_stride,
                       dst_y, width, dst_u, width / 2, dst_v, width / 2,
                       width, height);
    y = dst_y; u = dst_u; v = dst_v; uvs = width / 2;
    return true;
}

static inline void set_yuv_out_meta(uvc_frame_t *in, uvc_frame_t *out,
                                    uvc_frame_t *unused, int fmt, size_t step,
                                    bool set_step) {
    (void) unused;
    out->width = in->width;
    out->height = in->height;
    out->frame_format = (enum uvc_frame_format) fmt;
    if (set_step) out->step = step;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->source = in->source;
}

/** @brief Convert a planar YUV frame (I420/I422) to NV12
 * @ingroup frame
 */
int uvc_yuv_to_nv12(uvc_frame_t *in, uvc_frame_t *out) {
    YuvPlanes p;
    if (!get_yuv_planes(in, p)) return UVC_ERROR_INVALID_PARAM;

    const size_t y_stride = (in->width + 15) & ~15;
    const size_t uv_stride = y_stride;
    const size_t uv_height = (in->height + 1) / 2;
    const size_t required_size = y_stride * in->height + uv_stride * uv_height;
    if (uvc_ensure_frame_size(out, required_size) < 0)
        return UVC_ERROR_NO_MEM;

    uint8_t *out_data = (uint8_t *) out->data;
    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_NV12;
    if (out->library_owns_data)
        out->step = y_stride;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->source = in->source;

    const uint8_t *y, *u, *v;
    int ys, uvs;
    if (!get_i420_planes(in, p, y, u, v, ys, uvs)) return UVC_ERROR_INVALID_PARAM;
    return libyuv::I420ToNV12(y, ys, u, uvs, v, uvs,
                              out_data, y_stride,
                              out_data + y_stride * out->height, uv_stride,
                              out->width, out->height);
}

/** @brief Convert a planar YUV frame (I420/I422) to NV21
 * @ingroup frame
 */
int uvc_yuv_to_nv21(uvc_frame_t *in, uvc_frame_t *out) {
    YuvPlanes p;
    if (!get_yuv_planes(in, p)) return UVC_ERROR_INVALID_PARAM;

    const size_t y_stride = (in->width + 15) & ~15;
    const size_t vu_stride = y_stride;
    const size_t vu_height = (in->height + 1) / 2;
    const size_t required_size = y_stride * in->height + vu_stride * vu_height;
    if (uvc_ensure_frame_size(out, required_size) < 0)
        return UVC_ERROR_NO_MEM;

    uint8_t *out_data = (uint8_t *) out->data;
    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_NV21;
    if (out->library_owns_data)
        out->step = y_stride;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->source = in->source;

    const uint8_t *y, *u, *v;
    int ys, uvs;
    if (!get_i420_planes(in, p, y, u, v, ys, uvs)) return UVC_ERROR_INVALID_PARAM;
    return libyuv::I420ToNV21(y, ys, u, uvs, v, uvs,
                              out_data, y_stride,
                              out_data + y_stride * out->height, vu_stride,
                              out->width, out->height);
}

/** @brief Convert a planar YUV frame (I420/I422) to YUYV
 * @ingroup frame
 */
int uvc_yuv_to_yuyv(uvc_frame_t *in, uvc_frame_t *out) {
    YuvPlanes p;
    if (!get_yuv_planes(in, p)) return UVC_ERROR_INVALID_PARAM;

    if (uvc_ensure_frame_size(out, (size_t) in->width * in->height * PIXEL_YUYV) < 0)
        return UVC_ERROR_NO_MEM;

    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_YUYV;
    if (out->library_owns_data)
        out->step = in->width * PIXEL_YUYV;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->source = in->source;

    const uint8_t *y, *u, *v;
    int ys, uvs;
    if (!get_i420_planes(in, p, y, u, v, ys, uvs)) return UVC_ERROR_INVALID_PARAM;
    return libyuv::I420ToYUY2(y, ys, u, uvs, v, uvs,
                              (uint8_t *) out->data, out->step,
                              out->width, out->height);
}

/** @brief Convert a planar YUV frame (I420/I422) to RGBX
 * @ingroup frame
 */
int uvc_yuv_to_rgbx(uvc_frame_t *in, uvc_frame_t *out) {
    YuvPlanes p;
    if (!get_yuv_planes(in, p)) return UVC_ERROR_INVALID_PARAM;

    if (uvc_ensure_frame_size(out, (size_t) in->width * in->height * PIXEL_RGBX) < 0)
        return UVC_ERROR_NO_MEM;

    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_RGBX;
    if (out->library_owns_data)
        out->step = in->width * PIXEL_RGBX;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->source = in->source;

    if (p.is422) {
        return libyuv::J422ToABGR(p.y, p.y_stride, p.u, p.uv_stride, p.v, p.uv_stride,
                                  (uint8_t *) out->data, out->step,
                                  out->width, out->height);
    }
    return libyuv::J420ToABGR(p.y, p.y_stride, p.u, p.uv_stride, p.v, p.uv_stride,
                              (uint8_t *) out->data, out->step,
                              out->width, out->height);
}

/** @brief Convert a planar YUV frame (I420/I422) to RGB
 * @ingroup frame
 */
int uvc_yuv_to_rgb(uvc_frame_t *in, uvc_frame_t *out) {
    YuvPlanes p;
    if (!get_yuv_planes(in, p)) return UVC_ERROR_INVALID_PARAM;

    if (uvc_ensure_frame_size(out, (size_t) in->width * in->height * PIXEL_RGB) < 0)
        return UVC_ERROR_NO_MEM;

    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_RGB;
    if (out->library_owns_data)
        out->step = in->width * PIXEL_RGB;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->source = in->source;

    const uint8_t *y, *u, *v;
    int ys, uvs;
    if (!get_i420_planes(in, p, y, u, v, ys, uvs)) return UVC_ERROR_INVALID_PARAM;
    return libyuv::I420ToRAW(y, ys, u, uvs, v, uvs,
                             (uint8_t *) out->data, out->step,
                             out->width, out->height);
}

/** @brief Convert a planar YUV frame (I420/I422) to RGB565
 * @ingroup frame
 */
int uvc_yuv_to_rgb565(uvc_frame_t *in, uvc_frame_t *out) {
    YuvPlanes p;
    if (!get_yuv_planes(in, p)) return UVC_ERROR_INVALID_PARAM;

    if (uvc_ensure_frame_size(out, (size_t) in->width * in->height * PIXEL_RGB565) < 0)
        return UVC_ERROR_NO_MEM;

    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_RGB565;
    if (out->library_owns_data)
        out->step = in->width * PIXEL_RGB565;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->source = in->source;

    const uint8_t *y, *u, *v;
    int ys, uvs;
    if (!get_i420_planes(in, p, y, u, v, ys, uvs)) return UVC_ERROR_INVALID_PARAM;
    return libyuv::I420ToRGB565(y, ys, u, uvs, v, uvs,
                                (uint8_t *) out->data, out->step,
                                out->width, out->height);
}

/** @brief Convert a planar YUV frame (I420/I422) to BGR
 * @ingroup frame
 */
int uvc_yuv_to_bgr(uvc_frame_t *in, uvc_frame_t *out) {
    YuvPlanes p;
    if (!get_yuv_planes(in, p)) return UVC_ERROR_INVALID_PARAM;

    if (uvc_ensure_frame_size(out, (size_t) in->width * in->height * PIXEL_BGR) < 0)
        return UVC_ERROR_NO_MEM;

    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_BGR;
    if (out->library_owns_data)
        out->step = in->width * PIXEL_BGR;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->source = in->source;

    const uint8_t *y, *u, *v;
    int ys, uvs;
    if (!get_i420_planes(in, p, y, u, v, ys, uvs)) return UVC_ERROR_INVALID_PARAM;
    return libyuv::I420ToRGB24(y, ys, u, uvs, v, uvs,
                               (uint8_t *) out->data, out->step,
                               out->width, out->height);
}
/** @brief Convert an MJPEG frame to RGBX
 * @ingroup frame
 *
 * @param in MJPEG frame
 * @param out RGBX frame
 */
int uvc_mjpeg2rgbx_tj(uvc_frame_t *in, uvc_frame_t *out) {
    if (in->frame_format != UVC_FRAME_FORMAT_MJPEG)
        return UVC_ERROR_INVALID_PARAM;

    const int pixel_byte = 4;

    if (uvc_ensure_frame_size(out, in->width * in->height * pixel_byte) < 0)
        return UVC_ERROR_NO_MEM;

    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_RGBX;
    out->step = in->width * pixel_byte;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->capture_time_finished = in->capture_time_finished;
    out->source = in->source;

    return convert_mjpeg_to_rgbx_tj(in->data, in->data_bytes, out->data, out->width, out->height);
}

/** @brief Convert an MJPEG frame to RGBX
 * @ingroup frame
 *
 * @param in MJPEG frame
 * @param out RGBX frame
 */
int uvc_mjpeg2rgbx_new(uvc_frame_t *in, uvc_frame_t *out) {
    uint8_t *in_data = (uint8_t *) in->data;
    uint8_t *out_data = (uint8_t *) out->data;

    if (in->frame_format != UVC_FRAME_FORMAT_MJPEG)
        return UVC_ERROR_INVALID_PARAM;

    const int pixel_byte = 4;

    if (uvc_ensure_frame_size(out, in->width * in->height * pixel_byte) < 0)
        return UVC_ERROR_NO_MEM;

    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_RGBX;
    out->step = in->width * pixel_byte;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->capture_time_finished = in->capture_time_finished;
    out->source = in->source;

    int width = in->width;
    int height = in->height;
    unsigned char *srcNV21 = (unsigned char *) malloc(width * height * PIXEL_NV21);
    unsigned char *src_nv21_y_data = (unsigned char *) in;
    unsigned char *src_nv21_uv_data = (unsigned char *) in + width * height;

    int result = libyuv::MJPGToNV21(in_data, in->data_bytes,
                                    src_nv21_y_data, width, src_nv21_uv_data, width,
                                    width, height, width, height);
    if (result == 0) {
        result = libyuv::NV21ToRGB24(src_nv21_y_data, width, src_nv21_uv_data, width,
                                     out_data, width * PIXEL_RGB, width, height);
    }

    free(srcNV21);

    return result;
}

/** @brief Convert a frame from RGBX8888 to YUYV
 * @ingroup frame
 * @param ini RGBX8888 frame
 * @param out YUYV frame
 */
int uvc_rgbx_to_yuyv(uvc_frame_t *in, uvc_frame_t *out) {
    uint8_t *in_data = (uint8_t *) in->data;
    uint8_t *out_data = (uint8_t *) out->data;

    if (in->frame_format != UVC_FRAME_FORMAT_RGBX)
        return UVC_ERROR_INVALID_PARAM;

    if (uvc_ensure_frame_size(out, in->width * in->height * PIXEL_YUYV) < 0)
        return UVC_ERROR_NO_MEM;

    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_YUYV;
    if (out->library_owns_data)
        out->step = in->width * PIXEL_YUYV;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->source = in->source;

    int ret = UVC_SUCCESS;

    ret = libyuv::ABGRToYUY2(in_data, in->step, out_data, out->step, out->width, out->height);

    return  ret;
}

/** @brief Convert a frame from RGBX8888 to NV12
 * @ingroup frame
 * @param ini RGBX8888 frame
 * @param out NV12 frame
 */
int uvc_rgbx_to_nv12(uvc_frame_t *in, uvc_frame_t *out) {
    uint8_t *in_data = (uint8_t *) in->data;

    if (in->frame_format != UVC_FRAME_FORMAT_RGBX)
        return UVC_ERROR_INVALID_PARAM;

    // Ensure input stride is correct for RGBX (4 bytes per pixel)
    int src_stride = in->step;
    if (src_stride != (size_t)in->width * 4) {
        LOGW("uvc_rgbx_to_nv12: fixing input stride from %zu to %d", src_stride, in->width * 4);
        src_stride = in->width * 4;
    }

    // For NV12, Y stride = width, UV stride = width (interleaved UV)
    // Ensure output stride is properly aligned (16-byte for NEON)
    size_t y_stride = (in->width + 15) & ~15;  // Align to 16 bytes for NEON
    size_t uv_stride = y_stride;
    size_t uv_height = (in->height + 1) / 2;
    size_t required_size = y_stride * in->height + uv_stride * uv_height;

    if (uvc_ensure_frame_size(out, required_size) < 0)
        return UVC_ERROR_NO_MEM;

    // Get output pointer AFTER ensure_frame_size (it may have reallocated)
    uint8_t *out_data = (uint8_t *) out->data;

    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_NV12;
    if (out->library_owns_data)
        out->step = y_stride;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->source = in->source;

    int ret = UVC_SUCCESS;

    ret = libyuv::ABGRToNV12(in_data, src_stride, out_data, y_stride,
                             out_data + y_stride * out->height,
                             uv_stride, out->width, out->height);

    return  ret;
}

/** @brief Convert a frame from RGBX8888 to NV21
 * @ingroup frame
 * @param ini RGBX8888 frame
 * @param out NV21 frame
 */
int uvc_rgbx_to_nv21(uvc_frame_t *in, uvc_frame_t *out) {
    uint8_t *in_data = (uint8_t *) in->data;

    if (in->frame_format != UVC_FRAME_FORMAT_RGBX)
        return UVC_ERROR_INVALID_PARAM;

    // Ensure input stride is correct for RGBX (4 bytes per pixel)
    int src_stride = in->step;
    if (src_stride != (size_t)in->width * 4) {
        LOGW("uvc_rgbx_to_nv21: fixing input stride from %zu to %d", src_stride, in->width * 4);
        src_stride = in->width * 4;
    }

    // For NV21, Y stride = width, VU stride = width (interleaved VU)
    // Ensure output stride is properly aligned (16-byte for NEON)
    size_t y_stride = (in->width + 15) & ~15;  // Align to 16 bytes for NEON
    size_t vu_stride = y_stride;
    size_t vu_height = (in->height + 1) / 2;
    size_t required_size = y_stride * in->height + vu_stride * vu_height;

    if (uvc_ensure_frame_size(out, required_size) < 0)
        return UVC_ERROR_NO_MEM;

    // Get output pointer AFTER ensure_frame_size (it may have reallocated)
    uint8_t *out_data = (uint8_t *) out->data;

    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_NV21;
    if (out->library_owns_data)
        out->step = y_stride;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->source = in->source;

    int ret = UVC_SUCCESS;

    ret = libyuv::ABGRToNV21(in_data, src_stride, out_data, y_stride,
                             out_data + y_stride * out->height,
                             vu_stride, out->width, out->height);

    return  ret;
}

/** @brief Convert a frame from RGBX8888 to RGB
 * @ingroup frame
 * @param ini RGBX8888 frame
 * @param out RGB frame
 */
int uvc_rgbx_to_rgb(uvc_frame_t *in, uvc_frame_t *out) {
    uint8_t *in_data = (uint8_t *) in->data;
    uint8_t *out_data = (uint8_t *) out->data;

    if (in->frame_format != UVC_FRAME_FORMAT_RGBX)
        return UVC_ERROR_INVALID_PARAM;

    if (uvc_ensure_frame_size(out, in->width * in->height * PIXEL_RGB) < 0)
        return UVC_ERROR_NO_MEM;

    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_RGB;
    if (out->library_owns_data)
        out->step = in->width * PIXEL_RGB;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->source = in->source;

    int ret = UVC_SUCCESS;

    ret = libyuv::ABGRToRAW(in_data, in->step, out_data, out->step,
                            out->width, out->height);

    return  ret;
}

/** @brief Convert a frame from RGBX8888 to RGB565
 * @ingroup frame
 * @param ini RGBX8888 frame
 * @param out RGB565 frame
 */
int uvc_rgbx_to_rgb565(uvc_frame_t *in, uvc_frame_t *out) {
    uint8_t *in_data = (uint8_t *) in->data;
    uint8_t *out_data = (uint8_t *) out->data;

    if (in->frame_format != UVC_FRAME_FORMAT_RGBX)
        return UVC_ERROR_INVALID_PARAM;

    if (uvc_ensure_frame_size(out, in->width * in->height * PIXEL_RGB565) < 0)
        return UVC_ERROR_NO_MEM;

    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_RGB565;
    if (out->library_owns_data)
        out->step = in->width * PIXEL_RGB565;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->source = in->source;

    int ret = UVC_SUCCESS;

    ret = libyuv::ABGRToRGB565(in_data, in->step, out_data, out->step,
                               out->width, out->height);

    return  ret;
}

/** @brief Convert a frame from RGBX8888 to BGR
 * @ingroup frame
 * @param ini RGBX8888 frame
 * @param out BGR frame
 */
int uvc_rgbx_to_bgr(uvc_frame_t *in, uvc_frame_t *out) {
    uint8_t *in_data = (uint8_t *) in->data;
    uint8_t *out_data = (uint8_t *) out->data;

    if (in->frame_format != UVC_FRAME_FORMAT_RGBX)
        return UVC_ERROR_INVALID_PARAM;

    if (uvc_ensure_frame_size(out, in->width * in->height * PIXEL_BGR) < 0)
        return UVC_ERROR_NO_MEM;

    out->width = in->width;
    out->height = in->height;
    out->frame_format = UVC_FRAME_FORMAT_BGR;
    if (out->library_owns_data)
        out->step = in->width * PIXEL_BGR;
    out->sequence = in->sequence;
    out->capture_time = in->capture_time;
    out->source = in->source;

    int ret = UVC_SUCCESS;

    ret = libyuv::ABGRToRGB24(in_data, in->step, out_data, out->step,
                              out->width, out->height);

    return  ret;
}