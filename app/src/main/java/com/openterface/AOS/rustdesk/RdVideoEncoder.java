package com.openterface.AOS.rustdesk;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Hardware MediaCodec video encoder supporting VP8, H.264 and H.265 for the
 * RustDesk EncodedVideoFrame stream. H.264/H.265 output is normalised to
 * Annex-B and parameter sets (codec config) are prepended to keyframes so a
 * remote decoder can start decoding from any IDR frame without out-of-band
 * configuration.
 */
public final class RdVideoEncoder {
    private static final String TAG = "OP-RUSTDESK";

    public interface FrameListener {
        void onEncodedFrame(byte[] data, boolean keyFrame, long ptsMs);
    }

    private final int codec;
    private final int srcWidth;
    private final int srcHeight;
    private final int width;
    private final int height;
    private final int bitrate;
    private final int fps;
    private final int gopSeconds;
    private final FrameListener listener;

    private MediaCodec codecObj;
    private final MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
    private byte[] scaleBuf;
    private byte[] yPlane;
    private byte[] codecConfig;
    private int currentBitrate;
    private volatile boolean released = false;

    public RdVideoEncoder(int codec, int srcWidth, int srcHeight,
                          int maxWidth, int maxHeight, int fps,
                          int bitrate, FrameListener listener) {
        this(codec, srcWidth, srcHeight, maxWidth, maxHeight, fps, bitrate,
                RdCodecNegotiator.DEFAULT_GOP_SECONDS, listener);
    }

    public RdVideoEncoder(int codec, int srcWidth, int srcHeight,
                          int maxWidth, int maxHeight, int fps,
                          int bitrate, int gopSeconds, FrameListener listener) {
        this.codec = codec;
        this.srcWidth = srcWidth;
        this.srcHeight = srcHeight;
        int[] size = RdCodecNegotiator.encodeSize(srcWidth, srcHeight, maxWidth, maxHeight);
        this.width = size[0];
        this.height = size[1];
        this.fps = fps > 0 ? fps : 15;
        this.bitrate = bitrate > 0 ? bitrate : RdCodecNegotiator.bitrateFor(codec, width, height);
        this.currentBitrate = this.bitrate;
        this.gopSeconds = RdCodecNegotiator.clampGop(gopSeconds);
        this.listener = listener;
    }

    /** True when a hardware/software encoder supporting NV12 input exists for the codec. */
    public static boolean isEncoderAvailable(int codec) {
        try {
            return findEncoderInfo(RdCodecNegotiator.mimeFor(codec)) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Vendor prefixes of hardware (SoC) video encoder components. Before API 29
     * there is no MediaCodecInfo.isHardwareAccelerated() and the order returned
     * by MediaCodecList.REGULAR_CODECS is not a reliable hardware indicator, so
     * the component name is used to tell hardware encoders from software
     * fallbacks (OMX.google.*, c2.android.*, ...).
     */
    private static final String[] HARDWARE_CODEC_PREFIXES = {
            "OMX.qcom.", "c2.qti.",          // Qualcomm
            "OMX.Exynos.", "c2.exynos.",     // Samsung
            "OMX.MTK.", "c2.mtk.",           // MediaTek
            "OMX.hisi.", "c2.hisi.",         // HiSilicon
            "OMX.Nvidia.",                   // NVIDIA
            "OMX.Intel.",                    // Intel
            "OMX.rk.", "OMX.RK.", "c2.rockchip.", // Rockchip
            "OMX.amlogic.", "c2.amlogic.",   // Amlogic
            "OMX.Marvell.",                  // Marvell
    };

    /** True when the component name belongs to a known hardware codec vendor. */
    public static boolean isHardwareComponentName(String componentName) {
        if (componentName == null) return false;
        for (String prefix : HARDWARE_CODEC_PREFIXES) {
            if (componentName.startsWith(prefix)) return true;
        }
        return false;
    }

    private static boolean isHardwareEncoder(MediaCodecInfo ci) {
        if (isHardwareComponentName(ci.getName())) return true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // On Q+ the framework flag is authoritative for names we do not know.
            return ci.isHardwareAccelerated();
        }
        return false;
    }

    private static MediaCodecInfo findEncoderInfo(String mime) {
        MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
        MediaCodecInfo software = null;
        for (MediaCodecInfo ci : list.getCodecInfos()) {
            if (!ci.isEncoder()) continue;
            boolean typeOk = false;
            for (String t : ci.getSupportedTypes()) {
                if (t.equalsIgnoreCase(mime)) {
                    typeOk = true;
                    break;
                }
            }
            if (!typeOk) continue;
            if (!supportsSemiPlanar(ci, mime)) continue;
            if (isHardwareEncoder(ci)) return ci;
            if (software == null) software = ci;
        }
        return software;
    }

    private static boolean supportsSemiPlanar(MediaCodecInfo ci, String mime) {
        try {
            MediaCodecInfo.CodecCapabilities caps = ci.getCapabilitiesForType(mime);
            for (int fmt : caps.colorFormats) {
                if (fmt == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public void start() throws IOException {
        String mime = RdCodecNegotiator.mimeFor(codec);
        MediaCodecInfo info = findEncoderInfo(mime);
        String codecName = info != null ? info.getName() : null;
        try {
            codecObj = codecName != null
                    ? MediaCodec.createByCodecName(codecName)
                    : MediaCodec.createEncoderByType(mime);
            MediaFormat format = MediaFormat.createVideoFormat(mime, width, height);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar);
            format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
            format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, gopSeconds);
            if (info != null && codec != RdCodecNegotiator.CODEC_VP8) {
                try {
                    MediaCodecInfo.EncoderCapabilities ec =
                            info.getCapabilitiesForType(mime).getEncoderCapabilities();
                    if (ec != null && ec.isBitrateModeSupported(
                            MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)) {
                        format.setInteger(MediaFormat.KEY_BITRATE_MODE,
                                MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR);
                    }
                } catch (Exception ignored) {
                }
            }
            codecObj.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codecObj.start();
        } catch (Exception e) {
            release();
            throw new IOException("Failed to start " + RdCodecNegotiator.codecName(codec)
                    + " encoder (" + (codecName != null ? codecName : mime) + "): " + e.getMessage(), e);
        }
        if (width != srcWidth || height != srcHeight) {
            scaleBuf = new byte[width * height * 3 / 2];
            yPlane = new byte[width * height];
        }
        Log.i(TAG, RdCodecNegotiator.codecName(codec) + " encoder started ("
                + (codecName != null ? codecName : mime)
                + ", " + (info != null && isHardwareEncoder(info) ? "hardware" : "software") + "): "
                + srcWidth + "x" + srcHeight + " -> " + width + "x" + height
                + " @" + fps + "fps " + bitrate + "bps gop=" + gopSeconds + "s");
    }

    /**
     * Encode one NV12 frame (Y plane followed by interleaved UV, U first).
     * Dropping frames when the encoder is busy is intentional: it keeps the
     * UVC callback non-blocking and matches RustDesk's latency-first design.
     */
    public synchronized void encode(ByteBuffer nv12, long presentationTimeUs) {
        if (released || codecObj == null || nv12 == null) return;
        int needed = srcWidth * srcHeight * 3 / 2;
        if (nv12.remaining() < needed) {
            Log.w(TAG, "NV12 frame too small: " + nv12.remaining() + " < " + needed);
            return;
        }
        int inputIndex;
        try {
            inputIndex = codecObj.dequeueInputBuffer(0);
        } catch (IllegalStateException e) {
            return;
        }
        if (inputIndex < 0) {
            drain();
            return;
        }
        ByteBuffer input = codecObj.getInputBuffer(inputIndex);
        if (input == null) return;
        input.clear();
        if (width == srcWidth && height == srcHeight) {
            if (input.capacity() < needed) {
                codecObj.queueInputBuffer(inputIndex, 0, 0, presentationTimeUs, 0);
                return;
            }
            ByteBuffer src = nv12.duplicate();
            int pos = src.position();
            src.limit(pos + needed);
            input.put(src);
        } else {
            scaleNv12(nv12, scaleBuf);
            if (input.capacity() < needed) {
                codecObj.queueInputBuffer(inputIndex, 0, 0, presentationTimeUs, 0);
                return;
            }
            input.put(scaleBuf, 0, needed);
        }
        try {
            codecObj.queueInputBuffer(inputIndex, 0, needed, presentationTimeUs, 0);
        } catch (IllegalStateException e) {
            return;
        }
        drain();
    }

    private void drain() {
        while (!released && codecObj != null) {
            int outIndex;
            try {
                outIndex = codecObj.dequeueOutputBuffer(bufferInfo, 0);
            } catch (IllegalStateException e) {
                return;
            }
            if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) return;
            if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                onOutputFormatChanged();
                continue;
            }
            if (outIndex == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) continue;
            if (outIndex < 0) return;

            int size = bufferInfo.size;
            int flags = bufferInfo.flags;
            long ptsUs = bufferInfo.presentationTimeUs;
            byte[] data = null;
            if (size > 0) {
                ByteBuffer out = codecObj.getOutputBuffer(outIndex);
                if (out != null) {
                    data = new byte[size];
                    out.limit(bufferInfo.offset + size);
                    out.position(bufferInfo.offset);
                    out.get(data);
                }
            }
            codecObj.releaseOutputBuffer(outIndex, false);

            if (data == null) {
                if ((flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return;
                continue;
            }
            if ((flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                byte[] norm = RdBitstream.toAnnexB(data);
                if (norm != null && norm.length > 0) codecConfig = norm;
                continue;
            }

            byte[] frame = RdBitstream.toAnnexB(data);
            boolean key = (flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
                    || RdBitstream.containsIdr(codec, frame);
            if (key && codec != RdCodecNegotiator.CODEC_VP8
                    && codecConfig != null && codecConfig.length > 0
                    && !RdBitstream.containsParameterSets(codec, frame)) {
                frame = RdBitstream.concat(codecConfig, frame);
            }
            long ptsMs = ptsUs / 1000L;
            if (ptsMs < 0) ptsMs = 0;
            if (listener != null) listener.onEncodedFrame(frame, key, ptsMs);
        }
    }

    private void onOutputFormatChanged() {
        if (codecObj == null) return;
        try {
            MediaFormat fmt = codecObj.getOutputFormat();
            ByteArrayOutputStream csd = new ByteArrayOutputStream();
            for (String key : new String[]{"csd-0", "csd-1", "csd-2"}) {
                if (!fmt.containsKey(key)) continue;
                ByteBuffer b = fmt.getByteBuffer(key);
                if (b == null) continue;
                byte[] raw = new byte[b.remaining()];
                b.duplicate().get(raw);
                byte[] norm = RdBitstream.toAnnexB(raw);
                if (norm != null && norm.length > 0) csd.write(norm, 0, norm.length);
            }
            if (csd.size() > 0 && (codecConfig == null || codecConfig.length == 0)) {
                codecConfig = csd.toByteArray();
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to read encoder CSD: " + e.getMessage());
        }
    }

    /**
     * Dynamically change the encoder target bitrate (bps) at runtime. Used by
     * the server's congestion control: when the network path cannot carry the
     * configured bitrate the encoder is throttled so the frame rate stays up
     * instead of frames piling up in the socket and stalling the stream.
     */
    public synchronized void setBitrate(int bps) {
        if (released || codecObj == null || bps <= 0 || bps == currentBitrate) return;
        currentBitrate = bps;
        try {
            Bundle params = new Bundle();
            params.putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bps);
            codecObj.setParameters(params);
        } catch (Exception e) {
            Log.w(TAG, "Failed to set encoder bitrate " + bps + ": " + e.getMessage());
        }
    }

    public int getBitrate() {
        return currentBitrate;
    }

    /** Ask the encoder to emit a keyframe on the next frame (e.g. new client joined). */
    public synchronized void requestKeyFrame() {
        if (released || codecObj == null) return;
        try {
            Bundle params = new Bundle();
            params.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
            codecObj.setParameters(params);
        } catch (Exception ignored) {
        }
    }

    /** Nearest-neighbour NV12 downscale from srcWidth x srcHeight to width x height. */
    private void scaleNv12(ByteBuffer src, byte[] dst) {
        int base = src.position();
        int ySize = width * height;
        int uvWidth = width / 2;
        int uvHeight = height / 2;
        int srcYSize = srcWidth * srcHeight;
        int srcUvWidth = srcWidth / 2;
        byte[] y = yPlane != null ? yPlane : new byte[ySize];
        for (int row = 0; row < height; row++) {
            int sy = row * srcHeight / height;
            int rowOff = sy * srcWidth;
            int dstOff = row * width;
            for (int x = 0; x < width; x++) {
                y[dstOff + x] = src.get(base + rowOff + x * srcWidth / width);
            }
        }
        System.arraycopy(y, 0, dst, 0, ySize);
        for (int row = 0; row < uvHeight; row++) {
            int srcRow = srcYSize + (row * srcHeight / height) * srcUvWidth * 2;
            int dstRow = ySize + row * uvWidth * 2;
            for (int x = 0; x < uvWidth; x++) {
                int sx = (x * srcUvWidth / uvWidth) * 2;
                dst[dstRow + x * 2] = src.get(base + srcRow + sx);
                dst[dstRow + x * 2 + 1] = src.get(base + srcRow + sx + 1);
            }
        }
    }

    public synchronized void release() {
        released = true;
        MediaCodec c = codecObj;
        codecObj = null;
        if (c != null) {
            try {
                c.stop();
            } catch (Exception ignored) {
            }
            try {
                c.release();
            } catch (Exception ignored) {
            }
        }
        scaleBuf = null;
        yPlane = null;
        codecConfig = null;
        Log.i(TAG, RdCodecNegotiator.codecName(codec) + " encoder released");
    }

    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public int getCodec() { return codec; }
}
