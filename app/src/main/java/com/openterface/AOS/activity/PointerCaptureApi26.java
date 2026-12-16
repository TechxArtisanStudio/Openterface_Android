package com.openterface.AOS.activity;

import android.os.Build;
import android.view.View;

/**
 * Captured-pointer implementation for API 26+. This class is referenced only by
 * reflection from {@link PointerCaptureCompat}, so it is never loaded on API 25.
 */
public final class PointerCaptureApi26 {

    private PointerCaptureApi26() {
    }

    public static void install(View view, PointerCaptureCompat.Listener listener) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        view.setOnCapturedPointerListener((v, event) -> listener.onMotion(event));
        view.setFocusable(true);
        view.requestFocus();
    }

    public static void remove(View view) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        view.setOnCapturedPointerListener(null);
    }
}
