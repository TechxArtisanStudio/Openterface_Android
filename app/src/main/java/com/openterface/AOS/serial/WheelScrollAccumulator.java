package com.openterface.AOS.serial;

/**
 * Turns signed wheel deltas into whole wheel notches.
 *
 * A touchpad does not send one event per wheel notch: it sends a stream of small
 * deltas (fractional AXIS_VSCROLL values, or AXIS_GESTURE_SCROLL_Y_DISTANCE in
 * display pixels). Forwarding every event as one full notch made scrolling jump,
 * and dropping sub-notch deltas lost slow scrolling altogether, so the fractional
 * remainder is carried over between events.
 *
 * Units are wheel notches, positive = wheel up (matches AXIS_VSCROLL).
 */
public final class WheelScrollAccumulator {

    private float remainder;

    /**
     * Add a signed delta in wheel notches and return the whole notches that are
     * ready to be sent. The fractional remainder is kept for the next call.
     */
    public int add(float notches) {
        if (Float.isNaN(notches) || Float.isInfinite(notches)) {
            return 0;
        }
        remainder += notches;
        int steps = (int) remainder; // truncates toward zero, so the sign is preserved
        remainder -= steps;
        return steps;
    }

    public void reset() {
        remainder = 0f;
    }

    public float getRemainder() {
        return remainder;
    }

    /**
     * Convert a touchpad two-finger scroll distance to wheel notches.
     *
     * AXIS_GESTURE_SCROLL_Y_DISTANCE is positive when the content should scroll
     * down (wheel down), which is the opposite sign of AXIS_VSCROLL / wheel notches.
     */
    public static float pixelsToNotches(float scrollDistanceYpx, float pixelsPerNotch) {
        if (pixelsPerNotch <= 0f || Float.isNaN(scrollDistanceYpx)
                || Float.isInfinite(scrollDistanceYpx)) {
            return 0f;
        }
        return -scrollDistanceYpx / pixelsPerNotch;
    }

    /**
     * Pick the vertical scroll delta in wheel notches from the two axes a scroll
     * event can carry: AXIS_VSCROLL (already in wheel units) and, on Android 14+,
     * AXIS_GESTURE_SCROLL_Y_DISTANCE (in display pixels).
     */
    public static float verticalNotches(float vscroll, float gestureScrollYpx,
            float pixelsPerNotch) {
        if (vscroll != 0f) {
            return vscroll;
        }
        return pixelsToNotches(gestureScrollYpx, pixelsPerNotch);
    }
}
