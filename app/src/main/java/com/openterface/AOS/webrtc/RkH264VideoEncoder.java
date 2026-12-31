package com.openterface.AOS.webrtc;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;

import org.webrtc.EncodedImage;
import org.webrtc.VideoCodecStatus;
import org.webrtc.VideoEncoder;
import org.webrtc.VideoFrame;

import com.openterface.AOS.rustdesk.RdVideoEncoder;
import com.serenegiant.usb.UVCCamera;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/**
 * Hardware H.264 encoder backed directly by Android's MediaCodec
 * ({@code OMX.rk.video_encoder.avc} on Rockchip).
 *
 * <p>Why not libwebrtc's {@code HardwareVideoEncoder}: that class hardcodes
 * {@code KEY_I_FRAME_INTERVAL = 3600} seconds. With such a huge GOP the
 * Rockchip H.264 encoder sizes its POC LSB to 17 bits and writes an
 * out-of-spec SPS ({@code log2_max_pic_order_cnt_lsb_minus4 = 13}); browsers
 * (libwebrtc's SPS parser) reject it with "Failed to parse SPS NAL unit" and
 * never decode a frame. With a sane keyframe interval (2 s) the same encoder
 * emits a valid constrained-baseline SPS whose slices match.
 *
 * <p>The encoder takes I420 {@link VideoFrame}s and feeds NV12 byte buffers
 * to MediaCodec (no EGL / surface round trip), mirroring the configuration
 * proven by the RustDesk {@code RdVideoEncoder} path on this device.
 */
public final class RkH264VideoEncoder implements VideoEncoder {
    private static final String TAG = "OP-WEBRTC";
    private static final String MIME = "video/avc";
    private static final int KEYFRAME_INTERVAL_SEC = 2;
    private static final int MIN_BITRATE_BPS = 300_000;
    private static final int MAX_BITRATE_BPS = 20_000_000;
    private static final long DEQUEUE_TIMEOUT_US = 10_000;

    /**
     * Bitrate configured by the user (WebRtcConfig.getVideoBitrate()).
     * libwebrtc starts the encoder at its conservative default (often 300 kbps);
     * bump the initial KEY_BIT_RATE up to the configured value so the first
     * frames are not encoded at a starved bitrate.
     */
    private static volatile int preferredBitrateBps = 0;

    public static void setPreferredBitrateBps(int bps) {
        preferredBitrateBps = bps;
    }

    private static final class FrameMeta {
        final long ptsUs;
        final long captureTimeNs;
        final int rotation;
        final int width;
        final int height;

        FrameMeta(long ptsUs, long captureTimeNs, int rotation, int width, int height) {
            this.ptsUs = ptsUs;
            this.captureTimeNs = captureTimeNs;
            this.rotation = rotation;
            this.width = width;
            this.height = height;
        }
    }

    private final Object lock = new Object();
    private final ArrayDeque<FrameMeta> pending = new ArrayDeque<>();

    private MediaCodec codec;
    private volatile String codecName;
    private volatile Callback callback;
    private Thread outputThread;
    private volatile boolean running;

    private int width;
    private int height;
    private int bitrateBps = 2_000_000;
    private int fps = 30;
    private long droppedFrames = 0;
    private byte[] configBuffer;

    private byte[] uRow = new byte[0];
    private byte[] vRow = new byte[0];
    private byte[] uvRow = new byte[0];
    /** Use libyuv JNI for I420 -> NV12; disabled on first failure to use Java fallback. */
    private boolean nativeConversion = true;

    @Override
    public VideoCodecStatus initEncode(Settings settings, Callback callback) {
        if (settings == null) return VideoCodecStatus.ERR_PARAMETER;
        synchronized (lock) {
            stopCodecLocked();
            this.callback = callback;
            this.width = settings.width;
            this.height = settings.height;
            this.fps = clamp(settings.maxFramerate, 5, 60);
            int startBps = settings.startBitrate * 1000;
            int preferred = preferredBitrateBps;
            if (preferred > startBps) startBps = preferred;
            this.bitrateBps = clamp(startBps, MIN_BITRATE_BPS, MAX_BITRATE_BPS);
            if (width <= 0 || height <= 0) return VideoCodecStatus.ERR_PARAMETER;
            try {
                startCodecLocked();
            } catch (Throwable t) {
                Log.e(TAG, "RkH264 initEncode failed: " + t);
                stopCodecLocked();
                return VideoCodecStatus.ERROR;
            }
            running = true;
            outputThread = new Thread(this::outputLoop, "RkH264EncoderOut");
            outputThread.start();
            Log.i(TAG, "RkH264 encoder started: " + codecName
                    + (RdVideoEncoder.isHardwareComponentName(codecName) ? " (hardware)" : " (software)")
                    + " " + width + "x" + height
                    + " fps=" + fps + " bitrate=" + bitrateBps + " gop=" + KEYFRAME_INTERVAL_SEC + "s");
            return VideoCodecStatus.OK;
        }
    }

    private void startCodecLocked() throws Exception {
        configBuffer = null;
        pending.clear();
        codecName = pickCodecName();
        codec = codecName != null
                ? MediaCodec.createByCodecName(codecName)
                : MediaCodec.createEncoderByType(MIME);
        codecName = codec.getName();

        MediaFormat format = MediaFormat.createVideoFormat(MIME, width, height);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar);
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, KEYFRAME_INTERVAL_SEC);
        try {
            MediaCodecInfo info = null;
            for (MediaCodecInfo ci : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (ci.getName().equals(codecName)) {
                    info = ci;
                    break;
                }
            }
            if (info != null) {
                MediaCodecInfo.EncoderCapabilities ec =
                        info.getCapabilitiesForType(MIME).getEncoderCapabilities();
                if (ec != null && ec.isBitrateModeSupported(
                        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)) {
                    format.setInteger(MediaFormat.KEY_BITRATE_MODE,
                            MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR);
                }
            }
        } catch (Throwable ignored) {
        }
        Log.i(TAG, "RkH264 MediaFormat: " + format);
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        codec.start();
        int halfW = width / 2;
        if (uRow.length != halfW) {
            uRow = new byte[halfW];
            vRow = new byte[halfW];
            uvRow = new byte[halfW * 2];
        }
    }

    private static String pickCodecName() {
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            MediaCodecInfo fallback = null;
            for (MediaCodecInfo ci : list.getCodecInfos()) {
                if (!ci.isEncoder()) continue;
                boolean typeOk = false;
                for (String t : ci.getSupportedTypes()) {
                    if (!t.equalsIgnoreCase(MIME)) continue;
                    typeOk = true;
                    try {
                        MediaCodecInfo.CodecCapabilities caps = ci.getCapabilitiesForType(t);
                        boolean semiPlanar = false;
                        for (int fmt : caps.colorFormats) {
                            if (fmt == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) {
                                semiPlanar = true;
                                break;
                            }
                        }
                        if (!semiPlanar) typeOk = false;
                    } catch (Throwable ignored) {
                    }
                    break;
                }
                if (!typeOk) continue;
                // Pre-Q devices have no isHardwareAccelerated(); classify by the
                // known SoC vendor prefixes so a software encoder (OMX.google.*,
                // c2.android.*) is never mistaken for hardware just because it
                // comes first in REGULAR_CODECS order.
                boolean hardware = RdVideoEncoder.isHardwareComponentName(ci.getName())
                        || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                                && ci.isHardwareAccelerated());
                if (hardware && ci.getName().equalsIgnoreCase("OMX.rk.video_encoder.avc")) {
                    return ci.getName();
                }
                if (hardware && fallback == null) fallback = ci;
            }
            return fallback != null ? fallback.getName() : null;
        } catch (Throwable t) {
            Log.w(TAG, "pickCodecName failed: " + t);
            return null;
        }
    }

    @Override
    public VideoCodecStatus encode(VideoFrame frame, EncodeInfo info) {
        if (frame == null) return VideoCodecStatus.OK;
        boolean wantKey = false;
        if (info != null && info.frameTypes != null) {
            for (EncodedImage.FrameType ft : info.frameTypes) {
                if (ft == EncodedImage.FrameType.VideoFrameKey) {
                    wantKey = true;
                    break;
                }
            }
        }
        VideoFrame.Buffer buffer = frame.getBuffer();
        if (buffer == null) return VideoCodecStatus.ERROR;
        int fw = buffer.getWidth();
        int fh = buffer.getHeight();

        VideoFrame.I420Buffer i420;
        boolean owned = false;
        if (buffer instanceof VideoFrame.I420Buffer) {
            i420 = (VideoFrame.I420Buffer) buffer;
        } else {
            i420 = buffer.toI420();
            owned = true;
        }
        if (i420 == null) return VideoCodecStatus.ERROR;

        int inIndex;
        synchronized (lock) {
            if (!running || codec == null) {
                if (owned) i420.release();
                return VideoCodecStatus.UNINITIALIZED;
            }
            if (fw != width || fh != height) {
                if (owned) i420.release();
                return VideoCodecStatus.OK;
            }
            if (wantKey) requestSyncFrameLocked();
            try {
                inIndex = codec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US);
            } catch (IllegalStateException e) {
                if (owned) i420.release();
                return VideoCodecStatus.ERROR;
            }
        }
        if (inIndex < 0) {
            // Encoder has no free input buffer; drop the frame like the stock hardware encoder.
            droppedFrames++;
            if (droppedFrames == 1 || droppedFrames % 30 == 0) {
                Log.w(TAG, "Encoder input buffer unavailable, droppedFrames=" + droppedFrames);
            }
            if (owned) i420.release();
            return VideoCodecStatus.OK;
        }

        int needed = width * height * 3 / 2;
        ByteBuffer input = codec.getInputBuffer(inIndex);
        boolean queued = false;
        long ptsUs = frame.getTimestampNs() / 1000L;
        if (input != null && input.capacity() >= needed) {
            fillNv12(input, i420);
            synchronized (lock) {
                if (running && codec != null) {
                    try {
                        codec.queueInputBuffer(inIndex, 0, needed, ptsUs, 0);
                        pending.addLast(new FrameMeta(ptsUs, frame.getTimestampNs(),
                                frame.getRotation(), width, height));
                        queued = true;
                    } catch (IllegalStateException e) {
                        queued = false;
                    }
                }
            }
        }
        if (!queued) {
            synchronized (lock) {
                if (running && codec != null) {
                    try {
                        codec.queueInputBuffer(inIndex, 0, 0, ptsUs, 0);
                    } catch (IllegalStateException ignored) {
                    }
                }
            }
        }
        if (owned) i420.release();
        return VideoCodecStatus.OK;
    }

    private void requestSyncFrameLocked() {
        if (codec == null) return;
        try {
            Bundle b = new Bundle();
            b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
            codec.setParameters(b);
        } catch (Throwable t) {
            Log.w(TAG, "requestSyncFrame failed: " + t);
        }
    }

    /** Convert I420 planes (possibly padded strides) into packed NV12 (Y then interleaved UV). */
    private void fillNv12(ByteBuffer dst, VideoFrame.I420Buffer i420) {
        int w = width;
        int h = height;
        int needed = w * h * 3 / 2;
        if (nativeConversion && dst.isDirect()) {
            try {
                ByteBuffer y = i420.getDataY();
                ByteBuffer u = i420.getDataU();
                ByteBuffer v = i420.getDataV();
                if (y.isDirect() && u.isDirect() && v.isDirect()) {
                    dst.clear();
                    int rc = UVCCamera.nativeI420ToNV12(
                            y, i420.getStrideY(),
                            u, i420.getStrideU(),
                            v, i420.getStrideV(),
                            dst, w, w, h);
                    if (rc == 0) {
                        dst.position(0);
                        dst.limit(needed);
                        return;
                    }
                }
            } catch (Throwable t) {
                nativeConversion = false;
                Log.w(TAG, "native I420->NV12 unavailable, using Java conversion: " + t);
            }
        }
        fillNv12Java(dst, i420);
    }

    /** Java fallback conversion; used only if the libyuv JNI symbol is missing. */
    private void fillNv12Java(ByteBuffer dst, VideoFrame.I420Buffer i420) {
        dst.clear();
        int w = width;
        int h = height;
        ByteBuffer y = i420.getDataY().duplicate();
        int sy = i420.getStrideY();
        if (sy == w) {
            y.position(0);
            y.limit(w * h);
            dst.put(y);
        } else {
            for (int r = 0; r < h; r++) {
                y.position(r * sy);
                y.limit(r * sy + w);
                dst.put(y);
            }
        }
        int halfW = w / 2;
        int halfH = h / 2;
        ByteBuffer u = i420.getDataU().duplicate();
        ByteBuffer v = i420.getDataV().duplicate();
        int su = i420.getStrideU();
        int sv = i420.getStrideV();
        for (int r = 0; r < halfH; r++) {
            u.position(r * su);
            u.limit(r * su + halfW);
            u.get(uRow, 0, halfW);
            v.position(r * sv);
            v.limit(r * sv + halfW);
            v.get(vRow, 0, halfW);
            for (int c = 0; c < halfW; c++) {
                uvRow[2 * c] = uRow[c];
                uvRow[2 * c + 1] = vRow[c];
            }
            dst.put(uvRow, 0, w);
        }
        dst.flip();
    }

    private void outputLoop() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (true) {
            MediaCodec c;
            synchronized (lock) {
                if (!running || codec == null) break;
                c = codec;
            }
            int out;
            try {
                out = c.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US);
            } catch (IllegalStateException e) {
                break;
            }
            if (out == MediaCodec.INFO_TRY_AGAIN_LATER) continue;
            if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                Log.i(TAG, "RkH264 output format: " + c.getOutputFormat());
                continue;
            }
            if (out < 0) continue;
            try {
                handleOutput(c, out, info);
            } catch (Throwable t) {
                Log.w(TAG, "RkH264 handleOutput failed: " + t);
                try {
                    c.releaseOutputBuffer(out, false);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void handleOutput(MediaCodec c, int outIndex, MediaCodec.BufferInfo info) {
        int size = info.size;
        int flags = info.flags;
        byte[] data = null;
        if (size > 0) {
            ByteBuffer ob = c.getOutputBuffer(outIndex);
            if (ob != null) {
                data = new byte[size];
                ob.position(info.offset);
                ob.limit(info.offset + size);
                ob.get(data);
            }
        }
        c.releaseOutputBuffer(outIndex, false);
        if (data == null) return;

        if ((flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
            synchronized (lock) {
                configBuffer = data;
            }
            return;
        }

        boolean key = (flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0 || containsNalType(data, 5);
        FrameMeta meta;
        byte[] cfg;
        synchronized (lock) {
            cfg = configBuffer;
            meta = pending.pollFirst();
        }
        if (key && cfg != null && cfg.length > 0 && !containsNalType(data, 7)) {
            byte[] combined = new byte[cfg.length + data.length];
            System.arraycopy(cfg, 0, combined, 0, cfg.length);
            System.arraycopy(data, 0, combined, cfg.length, data.length);
            data = combined;
        }
        if (meta == null) {
            int w, h;
            synchronized (lock) {
                w = width;
                h = height;
            }
            meta = new FrameMeta(info.presentationTimeUs, info.presentationTimeUs * 1000L, 0, w, h);
        }
        ByteBuffer out = ByteBuffer.allocateDirect(data.length);
        out.put(data);
        out.flip();
        EncodedImage image = EncodedImage.builder()
                .setBuffer(out, () -> { })
                .setEncodedWidth(meta.width)
                .setEncodedHeight(meta.height)
                .setCaptureTimeNs(meta.captureTimeNs)
                .setRotation(meta.rotation)
                .setFrameType(key ? EncodedImage.FrameType.VideoFrameKey
                        : EncodedImage.FrameType.VideoFrameDelta)
                .createEncodedImage();
        Callback cb = callback;
        if (cb != null) {
            cb.onEncodedFrame(image, new CodecSpecificInfo());
        }
    }

    private static boolean containsNalType(byte[] data, int nalType) {
        int n = data.length;
        for (int i = 0; i + 3 < n; i++) {
            int scLen;
            if (data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 1) {
                scLen = 3;
            } else if (i + 4 < n && data[i] == 0 && data[i + 1] == 0
                    && data[i + 2] == 0 && data[i + 3] == 1) {
                scLen = 4;
            } else {
                continue;
            }
            int h = i + scLen;
            if (h < n && (data[h] & 0x1f) == nalType) return true;
        }
        return false;
    }

    @Override
    public VideoCodecStatus setRateAllocation(BitrateAllocation allocation, int framerate) {
        if (allocation == null) return VideoCodecStatus.ERR_PARAMETER;
        int sum = allocation.getSum();
        synchronized (lock) {
            if (sum > 0) {
                bitrateBps = clamp(sum, MIN_BITRATE_BPS, MAX_BITRATE_BPS);
            }
            if (codec != null && sum > 0) {
                try {
                    Bundle b = new Bundle();
                    b.putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bitrateBps);
                    codec.setParameters(b);
                } catch (Throwable t) {
                    Log.w(TAG, "setParameters(bitrate) failed: " + t);
                }
            }
        }
        return VideoCodecStatus.OK;
    }

    @Override
    public ScalingSettings getScalingSettings() {
        return ScalingSettings.OFF;
    }

    @Override
    public String getImplementationName() {
        String name = codecName;
        return name != null ? name : "RkH264VideoEncoder";
    }

    @Override
    public VideoCodecStatus release() {
        Thread t;
        synchronized (lock) {
            running = false;
            t = outputThread;
            outputThread = null;
        }
        if (t != null && t != Thread.currentThread()) {
            t.interrupt();
            try {
                t.join(1000);
            } catch (InterruptedException ignored) {
            }
        }
        synchronized (lock) {
            stopCodecLocked();
            callback = null;
        }
        return VideoCodecStatus.OK;
    }

    /** Stop and release the MediaCodec; caller holds lock. */
    private void stopCodecLocked() {
        if (codec != null) {
            try {
                codec.stop();
            } catch (Throwable ignored) {
            }
            try {
                codec.release();
            } catch (Throwable ignored) {
            }
            codec = null;
        }
        pending.clear();
        configBuffer = null;
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
