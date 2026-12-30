package com.openterface.AOS.rustdesk;

import android.util.Log;

import com.openterface.AOS.ICameraHelper;
import com.serenegiant.usb.IFrameCallback;
import com.serenegiant.usb.UVCCamera;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicIntegerArray;

/**
 * Bridges UVC camera NV12 frames to the RustDesk encoder.
 * Uses the same exclusive UVCCamera IFrameCallback mechanism as WebRtcFrameCapture.
 *
 * The UVC callback thread only copies the frame into one of two preallocated
 * ping-pong direct buffers and hands it off to RustDeskServerService, which
 * encodes on its own thread and calls the release callback when the buffer can
 * be reused. If both slots are still in flight the frame is dropped.
 */
public class RustDeskFrameCapture {
    private static final String TAG = "OP-RUSTDESK";
    private static final int POOL_SIZE = 2;

    public static final int DEFAULT_CAPTURE_TOLERANCE_PERCENT = 80;
    public static final int MIN_CAPTURE_TOLERANCE_PERCENT = 50;
    public static final int MAX_CAPTURE_TOLERANCE_PERCENT = 100;

    private final int targetFps;
    private long frameIntervalNs = 1_000_000_000L / 15;
    // Accept a frame once captureTolerancePercent% of the target interval has
    // elapsed. The UVC preview delivers ~30 fps (34 ms spacing) while the target
    // is 15 fps (67 ms); an exact ">= 67 ms" check drops two-frames-later frames
    // because 2 x 34 ms often lands a hair under 67 ms, capping the stream at
    // ~11 fps. Configurable via the RustDesk dialog; default 80%.
    private volatile long minFrameIntervalNs =
            (1_000_000_000L / 15) * DEFAULT_CAPTURE_TOLERANCE_PERCENT / 100;
    private volatile int captureTolerancePercent = DEFAULT_CAPTURE_TOLERANCE_PERCENT;
    private long lastFrameTimeNs = 0;
    private RustDeskServerService service;
    private int width;
    private int height;
    private final AtomicIntegerArray slotState = new AtomicIntegerArray(POOL_SIZE); // 0=free, 1=in use
    private volatile ByteBuffer[] pool;
    private final Object poolLock = new Object();

    private final IFrameCallback frameCallback = frame -> {
        long now = System.nanoTime();
        if (now - lastFrameTimeNs < minFrameIntervalNs) return;

        RustDeskServerService svc = service;
        if (svc == null || !svc.isRunning()) return;
        if (svc.isEncodeBusy()) return;
        frame.rewind();
        int size = frame.remaining();
        if (size <= 0) return;

        ByteBuffer[] p = acquirePool(size);
        if (p == null) return;
        int slot = acquireSlot();
        if (slot < 0) return; // both slots in flight: drop this frame
        lastFrameTimeNs = now;

        ByteBuffer buf = p[slot];
        frame.rewind();
        buf.clear();
        buf.put(frame);
        buf.flip();
        final int s = slot;
        boolean accepted = svc.onUvcFrame(buf, width, height, now,
                () -> slotState.set(s, 0));
        if (!accepted) slotState.set(s, 0);
    };

    private int acquireSlot() {
        for (int i = 0; i < POOL_SIZE; i++) {
            if (slotState.compareAndSet(i, 0, 1)) return i;
        }
        return -1;
    }

    private ByteBuffer[] acquirePool(int size) {
        ByteBuffer[] p = pool;
        if (p != null && p[0].capacity() >= size) return p;
        synchronized (poolLock) {
            p = pool;
            if (p != null && p[0].capacity() >= size) return p;
            // Only reallocate when no slot is in flight; otherwise drop this frame.
            if (p != null) {
                for (int i = 0; i < POOL_SIZE; i++) {
                    if (slotState.get(i) != 0) return null;
                }
            }
            ByteBuffer[] fresh = new ByteBuffer[POOL_SIZE];
            for (int i = 0; i < POOL_SIZE; i++) {
                fresh[i] = ByteBuffer.allocateDirect(size);
            }
            pool = fresh;
            return fresh;
        }
    }

    public RustDeskFrameCapture(int fps) {
        this(fps, DEFAULT_CAPTURE_TOLERANCE_PERCENT);
    }

    public RustDeskFrameCapture(int fps, int captureTolerancePercent) {
        this.targetFps = fps > 0 ? fps : 15;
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
        service = null;
        pool = null;
        for (int i = 0; i < POOL_SIZE; i++) slotState.set(i, 0);
        Log.i(TAG, "Frame capture stopped");
    }
}
