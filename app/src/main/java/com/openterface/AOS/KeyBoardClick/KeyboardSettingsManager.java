package com.openterface.AOS.KeyBoardClick;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;

/**
 * Manages keyboard settings including sound and vibration feedback
 */
public class KeyboardSettingsManager {
    private static final String TAG = "OP-KB";
    // Shared with the portrait Settings module (MainActivity.PREF_SETTINGS / KEY_* keys)
    private static final String PREF_NAME = "AppSettings";
    private static final String KEY_SOUND_ENABLED = "key_sound_enabled";
    private static final String KEY_SOUND_VOLUME = "key_sound_volume";
    private static final String KEY_VIBRATE_ENABLED = "key_vibrate_enabled";
    private static final String KEY_VIBRATE_STRENGTH = "key_vibrate_intensity";

    private final Context context;
    private final SharedPreferences prefs;
    private final Vibrator vibrator;
    private ToneGenerator toneGenerator;

    public KeyboardSettingsManager(Context context) {
        this.context = context;
        this.prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        this.vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
        int volume = getSoundVolume();
        this.toneGenerator = new ToneGenerator(AudioManager.STREAM_MUSIC, volume);
    }

    public boolean isSoundEnabled() {
        return prefs.getBoolean(KEY_SOUND_ENABLED, true);
    }

    public void setSoundEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply();
    }

    public int getSoundVolume() {
        return prefs.getInt(KEY_SOUND_VOLUME, 80);
    }

    public void setSoundVolume(int volume) {
        prefs.edit().putInt(KEY_SOUND_VOLUME, volume).apply();
        if (toneGenerator != null) {
            toneGenerator.release();
            toneGenerator = new ToneGenerator(AudioManager.STREAM_MUSIC, volume);
        }
    }

    public boolean isVibrateEnabled() {
        return prefs.getBoolean(KEY_VIBRATE_ENABLED, true);
    }

    public void setVibrateEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_VIBRATE_ENABLED, enabled).apply();
    }

    public int getVibrateStrength() {
        return prefs.getInt(KEY_VIBRATE_STRENGTH, 60);
    }

    public void setVibrateStrength(int strength) {
        prefs.edit().putInt(KEY_VIBRATE_STRENGTH, strength).apply();
    }

    /**
     * Play key click sound if enabled
     */
    public void playKeySound() {
        if (isSoundEnabled() && toneGenerator != null) {
            try {
                toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 50);
            } catch (Exception e) {
                Log.e(TAG, "Error playing key sound", e);
            }
        }
    }

    /**
     * Trigger vibration feedback if enabled.
     * Strength (0-100) maps to both duration (12-30 ms) and amplitude (1-255).
     */
    public void vibrate(android.view.View view) {
        if (!isVibrateEnabled() || vibrator == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                int strength = Math.max(0, Math.min(100, getVibrateStrength()));
                long milliseconds = 12 + Math.round(strength * 0.18f);   // 12-30 ms
                int amplitude = Math.max(1, Math.min(255, Math.round(strength * 2.55f))); // 1-255
                vibrator.vibrate(VibrationEffect.createOneShot(milliseconds, amplitude));
            } else {
                vibrator.vibrate(30);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error triggering vibration", e);
            // Fallback: window haptic feedback (does not need the vibrate path)
            if (view != null) {
                try {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                } catch (Exception ignored) {
                }
            }
        }
    }

    /**
     * Release resources
     */
    public void release() {
        if (toneGenerator != null) {
            toneGenerator.release();
            toneGenerator = null;
        }
    }
}
