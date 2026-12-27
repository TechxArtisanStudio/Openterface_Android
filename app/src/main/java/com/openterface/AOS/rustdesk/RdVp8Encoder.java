package com.openterface.AOS.rustdesk;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.util.Log;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Encodes UVC NV12 frames to VP8 via Android MediaCodec for RustDesk's
 * EncodedVideoFrame.vp8s stream.
 */
public final class RdVp8Encoder {
    private static final String TAG = "OP-RUSTDESK";
    private static final String MIME = "video/x-vnd.on2.vp8";

    public interface FrameListener {
        void onEncodedFrame(byte[] vp8, boolean keyFrame, long ptsMs);
    }

    private final int srcWidth;
    private final int srcHeight;
    private final int width;
    private final int height;
    private final int bitrate;
    private final int fps;
    private final FrameListener listener;

    private MediaCodec codec;
    private final MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
    private byte[] scaleBuf;
    private volatile boolean released = false;

    /**
     * @param maxWidth  Maximum encoded width (downscales NV12 input if larger)
     * @param maxHeight Maximum encoded height
     */
    public RdVp8Encoder(int srcWidth, int srcHeight, int maxWidth, int maxHeight, int fps,
                        int bitrate, FrameListener listener) {
        this.srcWidth = srcWidth;
        this.srcHeight = srcHeight;
        // VP8 encoders require even dimensions
        int w = Math.min(srcWidth, maxWidth) & ~1;
        int h = Math.min(srcHeight, maxHeight) & ~1;
        this.width = Math.max(2, w);
        this.height = Math.max(2, h);
        this.fps = fps > 0 ? fps : 15;
        this.bitrate = bitrate > 0 ? bitrate : 1_500_000;
        this.listener = listener;
    }

    public void start() throws IOException {
        codec = MediaCodec.createEncoderByType(MIME);
        MediaFormat format = MediaFormat.createVideoFormat(MIME, width, height);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar);
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        codec.start();
        if (width != srcWidth || height != srcHeight) {
            scaleBuf = new byte[width * height * 3 / 2];
        }
        Log.i(TAG, "VP8 encoder started: " + srcWidth + "x" + srcHeight + " -> "
                + width + "x" + height + " @" + fps + "fps " + bitrate + "bps");
    }

    /** Encode one NV12 frame (Y plane followed by interleaved UV, U first). */
    public void encode(ByteBuffer nv12, long presentationTimeUs) {
        if (released || codec == null || nv12 == null) return;
        int needed = srcWidth * srcHeight * 3 / 2;
        if (nv12.remaining() < needed) {
            Log.w(TAG, "NV12 frame too small: " + nv12.remaining() + " < " + needed);
            return;
        }
        byte[] frameData;
        ByteBuffer src = nv12.duplicate();
        if (scaleBuf != null) {
            scaleNv12(src, scaleBuf);
            frameData = scaleBuf;
        } else {
            frameData = new byte[needed];
            src.get(frameData);
        }

        int inputIndex;
        try {
            inputIndex = codec.dequeueInputBuffer(0);
        } catch (IllegalStateException e) {
            return;
        }
        if (inputIndex < 0) {
            // Encoder busy: drop this frame rather than block the camera callback
            return;
        }
        ByteBuffer input = codec.getInputBuffer(inputIndex);
        if (input == null || input.capacity() < frameData.length) return;
        input.clear();
        input.put(frameData);
        codec.queueInputBuffer(inputIndex, 0, frameData.length, presentationTimeUs, 0);
        drain();
    }

    private void drain() {
        while (!released) {
            int outIndex;
            try {
                outIndex = codec.dequeueOutputBuffer(bufferInfo, 0);
            } catch (IllegalStateException e) {
                return;
            }
            if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER
                    || outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED
                    || outIndex == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) {
                return;
            }
            if (outIndex < 0) return;
            ByteBuffer out = codec.getOutputBuffer(outIndex);
            if (out != null && bufferInfo.size > 0) {
                byte[] vp8 = new byte[bufferInfo.size];
                out.position(bufferInfo.offset);
                out.get(vp8);
                boolean key = (bufferInfo.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
                long ptsMs = Math.max(0, bufferInfo.presentationTimeUs / 1000L);
                if (listener != null) listener.onEncodedFrame(vp8, key, ptsMs);
            }
            codec.releaseOutputBuffer(outIndex, false);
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
        byte[] yPlane = new byte[ySize];
        for (int y = 0; y < height; y++) {
            int sy = y * srcHeight / height;
            int rowOff = sy * srcWidth;
            for (int x = 0; x < width; x++) {
                yPlane[y * width + x] = src.get(base + rowOff + x * srcWidth / width);
            }
        }
        System.arraycopy(yPlane, 0, dst, 0, ySize);
        for (int y = 0; y < uvHeight; y++) {
            int srcRow = srcYSize + (y * srcHeight / height) * srcUvWidth * 2;
            int dstRow = ySize + y * uvWidth * 2;
            for (int x = 0; x < uvWidth; x++) {
                int sx = (x * srcUvWidth / uvWidth) * 2;
                dst[dstRow + x * 2] = src.get(base + srcRow + sx);
                dst[dstRow + x * 2 + 1] = src.get(base + srcRow + sx + 1);
            }
        }
    }

    public void release() {
        released = true;
        if (codec != null) {
            try {
                codec.stop();
            } catch (Exception ignored) {}
            try {
                codec.release();
            } catch (Exception ignored) {}
            codec = null;
        }
        scaleBuf = null;
        Log.i(TAG, "VP8 encoder released");
    }

    public int getWidth() { return width; }
    public int getHeight() { return height; }
}
