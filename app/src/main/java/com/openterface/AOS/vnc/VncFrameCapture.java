package com.openterface.AOS.vnc;

import android.util.Log;

import com.serenegiant.usb.IFrameCallback;
import com.serenegiant.usb.UVCCamera;
import com.openterface.AOS.ICameraHelper;

import java.nio.ByteBuffer;

/**
 * Bridges UVC camera frames to the VNC server.
 * Uses IFrameCallback from libuvccamera to capture raw frames
 * and pushes them to VncServerService.
 */
public class VncFrameCapture {
    private static final String TAG = "OP-VNC";

    public static final int DEFAULT_CAPTURE_TOLERANCE_PERCENT = 80;
    public static final int MIN_CAPTURE_TOLERANCE_PERCENT = 50;
    public static final int MAX_CAPTURE_TOLERANCE_PERCENT = 100;

    private final int targetFps;
    private final long frameIntervalNs;
    // A frame is accepted once captureTolerancePercent% of the target interval
    // has elapsed. The UVC preview delivers ~30 fps (33 ms spacing) with jitter;
    // an exact 30 fps threshold (100%) drops every frame that lands a fraction
    // of a millisecond early, which otherwise caps the VNC stream at ~20 fps.
    // Configurable via VncServerConfig; default 80%.
    private volatile long minFrameIntervalNs;
    private volatile int captureTolerancePercent = DEFAULT_CAPTURE_TOLERANCE_PERCENT;
    private long lastFrameTimeNs = 0;

    private VncServerService vncService;
    private int width;
    private int height;

    private final IFrameCallback frameCallback = new IFrameCallback() {
        @Override
        public void onFrame(ByteBuffer frame) {
            // Rate limiting (configured tolerance window, see minFrameIntervalNs)
            long now = System.nanoTime();
            if (now - lastFrameTimeNs < minFrameIntervalNs) {
                return;
            }
            lastFrameTimeNs = now;

            // Only push if VNC service is running and has a client
            if (vncService == null || !vncService.isRunning()) {
                return;
            }

            // Push the JNI-owned direct NV12 buffer directly. pushFrame() ->
            // native vncServerPushNv12() converts NV12 straight into
            // libvncserver's RGBX framebuffer (libyuv NV12ToABGR) synchronously
            // within this callback, before UVCPreview recycles the frame. There
            // is no intermediate RGBX buffer and no full-frame memcpy.
            vncService.pushFrame(frame, width, height);
        }
    };

    /**
     * @param targetFps Target frame rate (0 = use 15)
     */
    public VncFrameCapture(int targetFps) {
        this(targetFps, DEFAULT_CAPTURE_TOLERANCE_PERCENT);
    }

    /**
     * @param targetFps Target frame rate (0 = use 15)
     * @param captureTolerancePercent Portion of the target frame interval that
     *        must elapse before a frame is accepted (clamped to
     *        {@link #MIN_CAPTURE_TOLERANCE_PERCENT}..{@link #MAX_CAPTURE_TOLERANCE_PERCENT}).
     *        100 = strict target fps, 80 = default, lower values accept more
     *        early frames caused by UVC callback jitter.
     */
    public VncFrameCapture(int targetFps, int captureTolerancePercent) {
        this.targetFps = targetFps > 0 ? targetFps : 15;
        this.frameIntervalNs = 1_000_000_000L / this.targetFps;
        setCaptureTolerancePercent(captureTolerancePercent);
    }

    /**
     * Update the frame pacing tolerance at runtime. Takes effect on the next
     * camera callback frame.
     */
    public void setCaptureTolerancePercent(int percent) {
        int clamped = Math.max(MIN_CAPTURE_TOLERANCE_PERCENT,
                Math.min(MAX_CAPTURE_TOLERANCE_PERCENT, percent));
        this.captureTolerancePercent = clamped;
        this.minFrameIntervalNs = this.frameIntervalNs * clamped / 100;
        Log.i(TAG, "Capture tolerance set to " + clamped + "% (min interval "
                + (minFrameIntervalNs / 1_000_000.0) + " ms)");
    }

    public int getCaptureTolerancePercent() {
        return captureTolerancePercent;
    }

    /**
     * Start capturing frames from the camera and pushing to VNC server.
     * Must be called after the camera is opened.
     */
    public void start(ICameraHelper cameraHelper, VncServerService vncService, int width, int height) {
        this.vncService = vncService;
        this.width = width;
        this.height = height;

        Log.i(TAG, "Starting frame capture: " + width + "x" + height + " @ " + targetFps + " fps");

        cameraHelper.setFrameCallback(frameCallback, UVCCamera.PIXEL_FORMAT_NV12);
    }

    /**
     * Stop frame capture.
     */
    public void stop(ICameraHelper cameraHelper) {
        if (cameraHelper != null) {
            cameraHelper.setFrameCallback(null, 0);
        }
        Log.i(TAG, "Frame capture stopped");
    }
}
