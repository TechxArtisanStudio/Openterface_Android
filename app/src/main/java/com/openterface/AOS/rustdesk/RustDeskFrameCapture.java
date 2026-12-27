package com.openterface.AOS.rustdesk;

import android.util.Log;

import com.openterface.AOS.ICameraHelper;
import com.serenegiant.usb.IFrameCallback;
import com.serenegiant.usb.UVCCamera;

import java.nio.ByteBuffer;

/**
 * Bridges UVC camera NV12 frames to the RustDesk VP8 encoder.
 * Uses the same exclusive UVCCamera IFrameCallback mechanism as WebRtcFrameCapture.
 */
public class RustDeskFrameCapture {
    private static final String TAG = "OP-RUSTDESK";

    private final int targetFps;
    private long frameIntervalNs = 1_000_000_000L / 15;
    private long lastFrameTimeNs = 0;
    private RustDeskServerService service;
    private int width;
    private int height;
    private ByteBuffer reuseBuffer;

    private final IFrameCallback frameCallback = frame -> {
        long now = System.nanoTime();
        if (now - lastFrameTimeNs < frameIntervalNs) return;
        lastFrameTimeNs = now;

        if (service == null || !service.isRunning()) return;
        frame.rewind();
        int size = frame.remaining();
        if (size <= 0) return;

        if (reuseBuffer == null || reuseBuffer.capacity() < size) {
            reuseBuffer = ByteBuffer.allocateDirect(size);
        }
        frame.rewind();
        reuseBuffer.clear();
        reuseBuffer.put(frame);
        reuseBuffer.flip();
        service.onUvcFrame(reuseBuffer, width, height, now);
    };

    public RustDeskFrameCapture(int fps) {
        this.targetFps = fps > 0 ? fps : 15;
        this.frameIntervalNs = 1_000_000_000L / this.targetFps;
    }

    public void start(ICameraHelper cameraHelper, RustDeskServerService service,
                      int width, int height) {
        this.service = service;
        this.width = width;
        this.height = height;
        Log.i(TAG, "Starting NV12 frame capture: " + width + "x" + height + " @" + targetFps + "fps");
        cameraHelper.setFrameCallback(frameCallback, UVCCamera.PIXEL_FORMAT_NV12);
    }

    public void stop(ICameraHelper cameraHelper) {
        if (cameraHelper != null) cameraHelper.setFrameCallback(null, 0);
        reuseBuffer = null;
        Log.i(TAG, "Frame capture stopped");
    }
}
