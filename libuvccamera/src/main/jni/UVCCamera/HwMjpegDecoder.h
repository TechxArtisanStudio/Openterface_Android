#ifndef UVC_CAMERA_HWMJPEGDECODER_H
#define UVC_CAMERA_HWMJPEGDECODER_H

#include "libUVCCamera.h"

// Hardware-accelerated MJPEG decode.
//
// Two backends are tried at runtime, per preview session:
//   A. Android MediaCodec decoder for "video/mjpeg" that must not be a
//      software component (OMX.google.* / c2.android.* / c2.google.*).
//   B. Vendor JPEG decoder fallback (dlopen "libhwjpeg.so", MpiJpegDecoder
//      backed by Rockchip MPP/VPU), used when MediaCodec exposes no usable
//      video/mjpeg decoder (e.g. Android 11 role-map gap on RK3568).
//
// Availability is detected at runtime, per preview session:
//   1. A decoder for video/mjpeg must exist and must not be a software
//      component (OMX.google.* / c2.android.* / c2.google.*).
//   2. The decoder is configured lazily from the first real frame (JPEG SOF
//      dimensions). The first successful hardware decode is offered to the
//      caller for a speed self-test against the software TurboJPEG path
//      (needsBenchmark() / confirmBenchmark() / rejectBenchmark()).
//   3. Any fatal failure (no codec, configure error, repeated decode
//      failures) permanently disables the hardware path for this instance so
//      the caller falls back to software decoding.
class HwMjpegDecoder {
public:
    HwMjpegDecoder();
    ~HwMjpegDecoder();

    // Returns 0 and fills `out` with a packed I420 frame
    // (frame_format == UVC_FRAME_FORMAT_YUV420, step == width) on success.
    // Returns non-zero if the hardware path is unavailable or failed; the
    // caller should decode with the software path instead.
    int decode(uvc_frame_t *in, uvc_frame_t *out);

    // True after the first successful hardware decode until
    // confirmBenchmark() / rejectBenchmark() is called.
    bool needsBenchmark() const { return mNeedsBenchmark; }
    void confirmBenchmark();
    void rejectBenchmark(const char *reason);

    bool isActive() const { return mActive; }
    bool isDisabled() const { return mDisabled; }
    const char *name() const;

private:
    struct Impl;

    int configure(uvc_frame_t *in);
    int configureMediaCodec(uvc_frame_t *in);
    int configureVendor(uvc_frame_t *in);
    int processOne(uvc_frame_t *in, uvc_frame_t *out, long long timeoutUs);
    int processVendorOne(uvc_frame_t *in, uvc_frame_t *out);
    void readOutputFormat();
    void disable(const char *reason);
    void releaseCodec();
    void releaseVendor();

    Impl *mImpl;
    bool mDisabled;
    bool mActive;
    bool mNeedsBenchmark;
    int mFailures;
    int mDecodedFrames;

    HwMjpegDecoder(const HwMjpegDecoder &);
    HwMjpegDecoder &operator=(const HwMjpegDecoder &);
};

#endif // UVC_CAMERA_HWMJPEGDECODER_H
