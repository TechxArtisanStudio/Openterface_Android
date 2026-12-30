package com.openterface.AOS.webrtc;

import android.util.Log;

import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.EglBase;
import org.webrtc.VideoCodecInfo;
import org.webrtc.VideoEncoder;
import org.webrtc.VideoEncoderFactory;

import java.util.Arrays;
import java.util.LinkedHashSet;

/**
 * Wraps {@link DefaultVideoEncoderFactory} and exposes H.264 before the
 * software VP8/VP9 encoders in the supported codec list.
 *
 * <p>libwebrtc's default factory lists software codecs first (VP8, VP9, ...)
 * and hardware codecs after (H.264, H.265), so the SDP answer / encoder
 * selection prefers libvpx software VP8 even on hardware that has a dedicated
 * H.264 encoder. Putting H.264 first steers negotiation to the hardware
 * encoder ({@code OMX.rk.video_encoder.avc} on Rockchip), while VP8/VP9 stay
 * available as fallbacks for clients that do not offer H.264.
 *
 * <p>The list is deduplicated: the delegate already contains the hardware
 * H.264/H.265 entries at the end, and listing them twice makes libwebrtc emit
 * duplicate payload types in the answer SDP.
 *
 * <p>{@link #createEncoder} returns {@link RkH264VideoEncoder} for H.264 (a
 * MediaCodec-backed encoder with a sane 2 s keyframe interval; libwebrtc's
 * own hardware encoder uses a 3600 s GOP which makes the Rockchip encoder emit
 * an invalid SPS), and delegates VP8/VP9/AV1 to
 * {@link DefaultVideoEncoderFactory} as software fallbacks.
 */
public final class PreferHardwareH264EncoderFactory implements VideoEncoderFactory {
    private static final String TAG = "OP-WEBRTC";

    private final VideoEncoderFactory delegate;

    public PreferHardwareH264EncoderFactory(EglBase.Context eglContext, boolean enableH264HighProfile) {
        this.delegate = new DefaultVideoEncoderFactory(eglContext, true, enableH264HighProfile);
    }

    @Override
    public VideoEncoder createEncoder(VideoCodecInfo info) {
        // H.264 goes through our own MediaCodec-backed encoder: libwebrtc's
        // HardwareVideoEncoder hardcodes a 3600 s keyframe interval, which makes
        // the Rockchip encoder emit an out-of-spec SPS that browsers reject.
        if (info != null && "H264".equalsIgnoreCase(info.name)) {
            return new RkH264VideoEncoder();
        }
        return delegate.createEncoder(info);
    }

    @Override
    public VideoCodecInfo[] getSupportedCodecs() {
        VideoCodecInfo[] all = delegate.getSupportedCodecs();
        if (all == null) {
            return new VideoCodecInfo[0];
        }
        // Hardware-capable codecs first (browsers support H.264, not H.265 in
        // WebRTC), then the untouched remainder (VP8, VP9, ...) in original
        // order. LinkedHashSet keeps each codec exactly once.
        LinkedHashSet<VideoCodecInfo> ordered = new LinkedHashSet<>();
        addByName(ordered, all, "H264");
        addByName(ordered, all, "H265");
        ordered.addAll(Arrays.asList(all));
        VideoCodecInfo[] result = ordered.toArray(new VideoCodecInfo[0]);
        Log.i(TAG, "Supported video codecs (preferred first): " + Arrays.toString(result));
        return result;
    }

    @Override
    public VideoEncoderFactory.VideoEncoderSelector getEncoderSelector() {
        return delegate.getEncoderSelector();
    }

    @Override
    public VideoCodecInfo[] getImplementations() {
        return delegate.getImplementations();
    }

    private static void addByName(LinkedHashSet<VideoCodecInfo> out, VideoCodecInfo[] all, String name) {
        for (VideoCodecInfo codec : all) {
            if (codec != null && name.equalsIgnoreCase(codec.name)) {
                out.add(codec);
            }
        }
    }
}
