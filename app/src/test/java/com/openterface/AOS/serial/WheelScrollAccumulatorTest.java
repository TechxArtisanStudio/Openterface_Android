package com.openterface.AOS.serial;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * Unit tests for WheelScrollAccumulator — conversion of touchpad scroll deltas
 * into whole wheel notches.
 */
public class WheelScrollAccumulatorTest {

    private static final float EPS = 1e-4f;

    @Test
    public void wholeNotchesPassThroughImmediately() {
        WheelScrollAccumulator acc = new WheelScrollAccumulator();
        // A mouse wheel event carries a full notch and must keep working as before.
        assertEquals(1, acc.add(1f));
        assertEquals(-1, acc.add(-1f));
        assertEquals(0f, acc.getRemainder(), EPS);
    }

    @Test
    public void fractionalDeltasAccumulateUntilWholeNotch() {
        WheelScrollAccumulator acc = new WheelScrollAccumulator();
        assertEquals(0, acc.add(0.4f));
        assertEquals(0, acc.add(0.4f));
        assertEquals(1, acc.add(0.4f));
        assertEquals(0.2f, acc.getRemainder(), EPS);
    }

    @Test
    public void negativeFractionalDeltasAccumulate() {
        WheelScrollAccumulator acc = new WheelScrollAccumulator();
        assertEquals(0, acc.add(-0.5f));
        assertEquals(-1, acc.add(-0.5f));
        assertEquals(0f, acc.getRemainder(), EPS);
    }

    @Test
    public void largeDeltaReturnsAllWholeNotches() {
        WheelScrollAccumulator acc = new WheelScrollAccumulator();
        assertEquals(3, acc.add(3.25f));
        assertEquals(0.25f, acc.getRemainder(), EPS);
    }

    @Test
    public void resetDropsRemainder() {
        WheelScrollAccumulator acc = new WheelScrollAccumulator();
        assertEquals(0, acc.add(0.75f));
        acc.reset();
        assertEquals(0f, acc.getRemainder(), EPS);
        assertEquals(0, acc.add(0.5f));
    }

    @Test
    public void invalidDeltasAreIgnored() {
        WheelScrollAccumulator acc = new WheelScrollAccumulator();
        assertEquals(0, acc.add(Float.NaN));
        assertEquals(0, acc.add(Float.POSITIVE_INFINITY));
        assertEquals(0, acc.add(Float.NEGATIVE_INFINITY));
        assertEquals(0f, acc.getRemainder(), EPS);
    }

    @Test
    public void gestureScrollDistanceConvertsPixelsToWheelNotches() {
        // AXIS_GESTURE_SCROLL_Y_DISTANCE is positive when scrolling down (wheel down),
        // while wheel notches are positive when scrolling up: the sign is inverted.
        assertEquals(-1f, WheelScrollAccumulator.pixelsToNotches(48f, 48f), EPS);
        assertEquals(1f, WheelScrollAccumulator.pixelsToNotches(-48f, 48f), EPS);
        assertEquals(-0.5f, WheelScrollAccumulator.pixelsToNotches(24f, 48f), EPS);
        assertEquals(0f, WheelScrollAccumulator.pixelsToNotches(0f, 48f), EPS);
    }

    @Test
    public void pixelsToNotchesRejectsInvalidInput() {
        assertEquals(0f, WheelScrollAccumulator.pixelsToNotches(48f, 0f), EPS);
        assertEquals(0f, WheelScrollAccumulator.pixelsToNotches(48f, -16f), EPS);
        assertEquals(0f, WheelScrollAccumulator.pixelsToNotches(Float.NaN, 48f), EPS);
        assertEquals(0f, WheelScrollAccumulator.pixelsToNotches(Float.POSITIVE_INFINITY, 48f), EPS);
    }

    @Test
    public void verticalNotchesPrefersVScrollWhenPresent() {
        // Mouse wheel (and touchpads that report classic wheel axes): AXIS_VSCROLL wins.
        assertEquals(-2f, WheelScrollAccumulator.verticalNotches(-2f, 96f, 48f), EPS);
    }

    @Test
    public void verticalNotchesFallsBackToGestureDistance() {
        // Newer touchpads report no AXIS_VSCROLL, only the gesture scroll distance.
        assertEquals(-1f, WheelScrollAccumulator.verticalNotches(0f, 48f, 48f), EPS);
        assertEquals(0f, WheelScrollAccumulator.verticalNotches(0f, 0f, 48f), EPS);
    }

    @Test
    public void touchpadStreamAccumulatesToOneNotch() {
        // Simulates a touchpad sending 16px per event at 48px per notch while the user
        // scrolls down (positive gesture distance): the first two events stay below a
        // notch, the third one emits one wheel-down notch.
        WheelScrollAccumulator acc = new WheelScrollAccumulator();
        float pxPerNotch = 48f;
        assertEquals(0, acc.add(WheelScrollAccumulator.pixelsToNotches(16f, pxPerNotch)));
        assertEquals(0, acc.add(WheelScrollAccumulator.pixelsToNotches(16f, pxPerNotch)));
        assertEquals(-1, acc.add(WheelScrollAccumulator.pixelsToNotches(16f, pxPerNotch)));
    }
}
