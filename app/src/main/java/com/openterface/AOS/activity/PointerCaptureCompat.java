package com.openterface.AOS.activity;

import android.os.Build;
import android.view.MotionEvent;
import android.view.View;

/**
 * Pointer input compatibility for Android 7.1.1 (API 25).
 *
 * On API 26+ the captured-pointer listener is loaded reflectively from a
 * separate class, so Android 7.1.1 never resolves the missing
 * android.view.View$OnCapturedPointerListener interface while loading this class.
 */
public final class PointerCaptureCompat {

    public interface Listener {
        boolean onMotion(MotionEvent event);
    }

    private PointerCaptureCompat() {
    }

    public static void install(View view, Listener listener) {
        if (view == null || listener == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                Class<?> impl = Class.forName("com.openterface.AOS.activity.PointerCaptureApi26");
                impl.getMethod("install", View.class, Listener.class).invoke(null, view, listener);
                return;
            } catch (Throwable ignored) {
                // Fall back to generic motion if the captured-pointer path is unavailable.
            }
        }
        view.setOnGenericMotionListener((v, event) -> {
            int action = event.getAction();
            if (action == MotionEvent.ACTION_HOVER_MOVE || action == MotionEvent.ACTION_MOVE) {
                return listener.onMotion(event);
            }
            return false;
        });
        view.setFocusable(true);
        view.requestFocus();
    }

    public static void remove(View view) {
        if (view == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                Class<?> impl = Class.forName("com.openterface.AOS.activity.PointerCaptureApi26");
                impl.getMethod("remove", View.class).invoke(null, view);
            } catch (Throwable ignored) {
                // Nothing to remove on this device.
            }
        }
        view.setOnGenericMotionListener(null);
    }
}
