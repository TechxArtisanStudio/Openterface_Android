package com.openterface.AOS.webrtc;

import android.graphics.ImageFormat;
import android.util.Log;

import org.webrtc.JavaI420Buffer;
import org.webrtc.VideoFrame;
import org.webrtc.VideoCapturer;
import org.webrtc.CapturerObserver;
import org.webrtc.SurfaceTextureHelper;

import com.serenegiant.usb.UVCCamera;

import java.nio.ByteBuffer;

/**
 * Custom WebRTC VideoCapturer that feeds UVC camera frames into WebRTC.
 * Bridges the IFrameCallback NV12 frames from libuvccamera to WebRTC's VideoFrame pipeline.
 * WebRTC's internal encoder (MediaCodec H264) handles the rest automatically.
 */
public class WebRtcFrameCapturer implements VideoCapturer {
    private static final String TAG = "OP-WEBRTC";

    private CapturerObserver capturerObserver;
    private SurfaceTextureHelper surfaceTextureHelper;
    private int width;
    private int height;
    private int targetFps;
    private long frameIntervalNs;
    private long lastFrameTimeNs = 0;
    private int rotation = 0;

    private volatile boolean isRunning;

    /**
     * @param width  Frame width
     * @param height Frame height
     * @param fps    Target frame rate
     */
    public WebRtcFrameCapturer(int width, int height, int fps) {
        this.width = width;
        this.height = height;
        this.targetFps = fps > 0 ? fps : 30;
        this.frameIntervalNs = 1_000_000_000L / this.targetFps;
        Log.i(TAG, "Created capturer: " + width + "x" + height + " @ " + this.targetFps + "fps");
    }

    public void setRotation(int rotation) {
        this.rotation = rotation;
    }

    @Override
    public void initialize(SurfaceTextureHelper surfaceTextureHelper, android.content.Context context,
                           CapturerObserver capturerObserver) {
        this.capturerObserver = capturerObserver;
        this.surfaceTextureHelper = surfaceTextureHelper;
        this.isRunning = true;

        capturerObserver.onCapturerStarted(true);

        Log.i(TAG, "Capturer initialized");
    }

    @Override
    public void startCapture(int width, int height, int fps) {
        this.width = width;
        this.height = height;
        this.targetFps = fps;
        this.frameIntervalNs = 1_000_000_000L / fps;
        Log.i(TAG, "Start capture: " + width + "x" + height + " @ " + fps + "fps");
    }

    @Override
    public void stopCapture() {
        isRunning = false;
        if (capturerObserver != null) {
            capturerObserver.onCapturerStopped();
        }
        Log.i(TAG, "Capture stopped");
    }

    @Override
    public void changeCaptureFormat(int width, int height, int fps) {
        this.width = width;
        this.height = height;
        this.targetFps = fps;
        this.frameIntervalNs = 1_000_000_000L / fps;
        Log.i(TAG, "Format changed: " + width + "x" + height + " @ " + fps + "fps");
    }

    @Override
    public boolean isScreencast() {
        return false;
    }

    @Override
    public void dispose() {
        isRunning = false;
        capturerObserver = null;
        surfaceTextureHelper = null;
        Log.i(TAG, "Capturer disposed");
    }

    /**
     * Feed a frame from the UVC camera into WebRTC.
     * The frame must be in PIXEL_FORMAT_NV12 format.
     *
     * @param nv12Buffer NV12 buffer from UVC camera
     * @param width      Frame width (must match capturer width)
     * @param height     Frame height (must match capturer height)
     * @param timestampNs Frame timestamp in nanoseconds
     * @param rotation   Frame rotation (0, 90, 180, or 270 degrees)
     */
    private int frameProcessedCount = 0;

    public void onFrame(ByteBuffer nv12Buffer, int width, int height, long timestampNs, int rotation) {
        if (!isRunning || nv12Buffer == null) {
            Log.w(TAG, "Frame dropped early: isRunning=" + isRunning + " buffer=" + (nv12Buffer != null));
            return;
        }

        // Take a local snapshot to avoid race condition with dispose()
        CapturerObserver observer = capturerObserver;
        if (observer == null) {
            Log.w(TAG, "Frame dropped: capturerObserver is null (disposed?)");
            return;
        }

        // Dynamically update capture format if frame dimensions differ from initialized dimensions
        // This handles the case where WebRTC starts before camera is fully initialized
        if (width != this.width || height != this.height) {
            Log.i(TAG, "Frame dimension mismatch: capturer=" + this.width + "x" + this.height +
                    " frame=" + width + "x" + height + ". Updating capture format.");
            this.width = width;
            this.height = height;
        }

        // Rate limiting
        long now = System.nanoTime();
        if (now - lastFrameTimeNs < frameIntervalNs) {
            return;
        }
        lastFrameTimeNs = now;

        frameProcessedCount++;
        if (frameProcessedCount <= 3 || frameProcessedCount % 30 == 0) {
            Log.i(TAG, "Processing frame: #" + frameProcessedCount + " " + width + "x" + height +
                    " rotation=" + rotation + " bufferPosition=" + nv12Buffer.position() +
                    " bufferRemaining=" + nv12Buffer.remaining());
        }

        try {
            // Convert NV12 to I420 for WebRTC
            JavaI420Buffer i420Buffer = convertYuv420ToRgb(nv12Buffer, width, height);

            if (i420Buffer == null) {
                Log.e(TAG, "I420 buffer is null!");
                return;
            }

            // Create WebRTC VideoFrame with rotation
            VideoFrame videoFrame = new VideoFrame(i420Buffer, rotation, timestampNs);

            // Pass to WebRTC
            observer.onFrameCaptured(videoFrame);

            // Release the frame
            videoFrame.release();

            if (frameProcessedCount <= 3 || frameProcessedCount % 30 == 0) {
                Log.i(TAG, "Frame delivered to WebRTC: #" + frameProcessedCount);
            }

        } catch (Throwable t) {
            // Catch Throwable (not just Exception): NoSuchMethodError / NoClassDefFoundError
            // from older Android runtimes surface here and used to be swallowed by JNI.
            Log.e(TAG, "Error processing frame", t);
        }
    }

    // Scratch row buffers reused across frames to avoid per-frame allocations
    private byte[] yRowBuf;
    private byte[] uvRowBuf;
    private byte[] uRowBuf;
    private byte[] vRowBuf;

    private void ensureScratchBuffers(int width, int uvWidth) {
        if (yRowBuf == null || yRowBuf.length != width) {
            yRowBuf = new byte[width];
            uvRowBuf = new byte[uvWidth * 2];
            uRowBuf = new byte[uvWidth];
            vRowBuf = new byte[uvWidth];
        }
    }

    /**
     * Convert NV12 buffer to I420 (YUV420 planar) format for WebRTC.
     * NV12 has Y plane followed by interleaved UV plane.
     * I420 has separate Y, U, V planes.
     *
     * Fast path: native libyuv::NV12ToI420 (JNI, in libUVCCamera). The Java row
     * loops below are kept as a fallback for environments where the native
     * symbol is unavailable. Source stride is 16-byte aligned because the
     * UVC callback buffer is produced by uvc_yuv_to_nv12().
     */
    private JavaI420Buffer convertYuv420ToRgb(ByteBuffer nv12Buffer, int width, int height) {
        int ySize = width * height;
        int uvWidth = width / 2;
        int uvHeight = height / 2;
        int uvRowBytes = uvWidth * 2;
        int uvSize = uvRowBytes * uvHeight;

        // Allocate I420 buffer
        JavaI420Buffer i420Buffer = JavaI420Buffer.allocate(width, height);

        // Get direct buffers from I420 buffer
        ByteBuffer yPlane = i420Buffer.getDataY();
        ByteBuffer uPlane = i420Buffer.getDataU();
        ByteBuffer vPlane = i420Buffer.getDataV();

        int yStride = i420Buffer.getStrideY();
        int uStride = i420Buffer.getStrideU();
        int vStride = i420Buffer.getStrideV();

        // Make sure nv12 buffer is at position 0
        int originalPosition = nv12Buffer.position();
        nv12Buffer.rewind();

        // Check if NV12 buffer has expected size
        int expectedSize = ySize + uvSize; // Y + UV (interleaved)
        int actualSize = nv12Buffer.remaining();
        if (actualSize < expectedSize) {
            Log.e(TAG, "NV12 buffer too small: expected=" + expectedSize + " actual=" + actualSize);
            nv12Buffer.position(originalPosition);
            return null;
        }

        // Fast path: native libyuv NV12 -> I420 into the I420 planes.
        int srcStride = (width + 15) & ~15; // matches uvc_yuv_to_nv12()
        boolean converted = false;
        if (actualSize >= srcStride * height + srcStride * ((height + 1) / 2)) {
            try {
                UVCCamera.nativeNv12ToI420(nv12Buffer, srcStride,
                        yPlane, yStride, uPlane, uStride, vPlane, vStride, width, height);
                converted = true;
            } catch (Throwable t) {
                Log.w(TAG, "Native NV12->I420 unavailable, using Java conversion: " + t);
            }
        }
        if (converted) {
            nv12Buffer.position(originalPosition);
            logDiagnostic(yPlane, uPlane, vPlane, ySize, yStride, uStride, vStride);
            return i420Buffer;
        }

        ensureScratchBuffers(width, uvWidth);

        // Copy Y plane row by row (Y layout is identical in NV12 and I420)
        for (int j = 0; j < height; j++) {
            nv12Buffer.get(yRowBuf, 0, width);
            yPlane.position(j * yStride);
            yPlane.put(yRowBuf, 0, width);
        }

        // De-interleave UV plane: NV12 UVUVUV... -> I420 separate U and V planes
        for (int j = 0; j < uvHeight; j++) {
            nv12Buffer.get(uvRowBuf, 0, uvRowBytes);
            for (int i = 0; i < uvWidth; i++) {
                uRowBuf[i] = uvRowBuf[i * 2];
                vRowBuf[i] = uvRowBuf[i * 2 + 1];
            }
            uPlane.position(j * uStride);
            uPlane.put(uRowBuf, 0, uvWidth);
            vPlane.position(j * vStride);
            vPlane.put(vRowBuf, 0, uvWidth);
        }

        nv12Buffer.position(originalPosition);

        logDiagnostic(yPlane, uPlane, vPlane, ySize, yStride, uStride, vStride);

        return i420Buffer;
    }

    // Diagnostic: verify I420 output for the first few frames.
    private void logDiagnostic(ByteBuffer yPlane, ByteBuffer uPlane, ByteBuffer vPlane,
                               int ySize, int yStride, int uStride, int vStride) {
        if (frameProcessedCount <= 5) {
            byte firstY = yPlane.get(0);
            byte midY = yPlane.get(ySize / 2);
            byte firstU = uPlane.get(0);
            byte firstV = vPlane.get(0);
            Log.i(TAG, "NV12->I420 diagnostic #" + frameProcessedCount +
                    " firstY=" + (firstY & 0xFF) +
                    " midY=" + (midY & 0xFF) +
                    " firstU=" + (firstU & 0xFF) +
                    " firstV=" + (firstV & 0xFF) +
                    " yStride=" + yStride + " uStride=" + uStride + " vStride=" + vStride);
        }
    }
}
