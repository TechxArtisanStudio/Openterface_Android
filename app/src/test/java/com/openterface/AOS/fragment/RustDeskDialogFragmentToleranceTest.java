package com.openterface.AOS.fragment;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Test;

/**
 * Unit tests for the RustDesk capture tolerance stored in the dialog prefs.
 */
public class RustDeskDialogFragmentToleranceTest {

    @Test
    public void captureTolerance_defaultsTo80WhenUnset() {
        Context ctx = mock(Context.class);
        SharedPreferences prefs = mock(SharedPreferences.class);
        when(ctx.getSharedPreferences("rustdesk_relay_settings", Context.MODE_PRIVATE))
                .thenReturn(prefs);
        when(prefs.getInt("capture_tolerance_percent", 80)).thenReturn(80);

        assertEquals(80, RustDeskDialogFragment.getCaptureTolerancePercent(ctx));
    }

    @Test
    public void captureTolerance_readsPersistedValue() {
        Context ctx = mock(Context.class);
        SharedPreferences prefs = mock(SharedPreferences.class);
        when(ctx.getSharedPreferences("rustdesk_relay_settings", Context.MODE_PRIVATE))
                .thenReturn(prefs);
        when(prefs.getInt("capture_tolerance_percent", 80)).thenReturn(95);

        assertEquals(95, RustDeskDialogFragment.getCaptureTolerancePercent(ctx));
    }

    @Test
    public void captureTolerance_isClampedToValidRange() {
        Context ctx = mock(Context.class);
        SharedPreferences prefs = mock(SharedPreferences.class);
        when(ctx.getSharedPreferences("rustdesk_relay_settings", Context.MODE_PRIVATE))
                .thenReturn(prefs);

        when(prefs.getInt("capture_tolerance_percent", 80)).thenReturn(10);
        assertEquals(RustDeskDialogFragment.MIN_CAPTURE_TOLERANCE_PERCENT,
                RustDeskDialogFragment.getCaptureTolerancePercent(ctx));

        when(prefs.getInt("capture_tolerance_percent", 80)).thenReturn(500);
        assertEquals(RustDeskDialogFragment.MAX_CAPTURE_TOLERANCE_PERCENT,
                RustDeskDialogFragment.getCaptureTolerancePercent(ctx));

        assertEquals(100, RustDeskDialogFragment.clampCaptureTolerance(100));
        assertEquals(50, RustDeskDialogFragment.clampCaptureTolerance(0));
    }
}
