package com.openterface.AOS.view;

import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.PopupWindow;
import android.widget.TextView;

import com.openterface.AOS.R;

/**
 * Key preview popup - shows a bubble above the keyboard panel so the pressed key
 * (or the current sticky chord) is clearly readable, away from the finger.
 * Reference: KeyCMD BasicKeyPreview implementation
 */
public class KeyPreviewPopup {
    /** How long the bubble lingers after the finger lifts so quick taps stay readable. */
    private static final long DISMISS_LINGER_MS = 550;
    /** Gap between the top edge of the keyboard panel and the bubble. */
    private static final int KEYBOARD_LIFT_DP = 14;
    /** Minimum lift above the anchor when no keyboard container can be found. */
    private static final int FALLBACK_LIFT_DP = 64;
    /** Small gap between the anchor key and the bubble in the fallback layout. */
    private static final int ANCHOR_GAP_DP = 4;

    private final Context context;
    private PopupWindow popupWindow;
    private TextView textView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideRunnable = new Runnable() {
        @Override
        public void run() {
            hideNow();
        }
    };

    public KeyPreviewPopup(Context context) {
        this.context = context;
        initPopup();
    }

    private void initPopup() {
        View view = LayoutInflater.from(context).inflate(R.layout.key_preview_popup, null);
        textView = view.findViewById(R.id.key_preview_text);
        // Set text color based on current theme (dark = white, light = black)
        textView.setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.popup_text));

        popupWindow = new PopupWindow(view,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        popupWindow.setClippingEnabled(true);
        popupWindow.setTouchable(false);
        popupWindow.setFocusable(false);
        popupWindow.setElevation(6 * context.getResources().getDisplayMetrics().density);
    }

    /**
     * Show popup above the keyboard panel (centered horizontally on the pressed key)
     * @param anchor The button being pressed
     * @param keyLabel Text to display (e.g., "A", "Ctrl", "Ctrl + X")
     */
    public void show(View anchor, String keyLabel) {
        if (popupWindow == null || anchor == null || keyLabel == null || keyLabel.isEmpty()) {
            return;
        }

        // A new key is being pressed: cancel any pending delayed hide from the last tap
        handler.removeCallbacks(hideRunnable);

        textView.setText(keyLabel);

        // Measure the popup to get its size
        textView.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        );
        int popupWidth = textView.getMeasuredWidth();
        int popupHeight = textView.getMeasuredHeight();

        // Get anchor position on screen
        int[] location = new int[2];
        anchor.getLocationOnScreen(location);
        int anchorLeft = location[0];
        int anchorTop = location[1];
        int anchorWidth = anchor.getWidth();
        int anchorHeight = anchor.getHeight();

        // Get visible display frame to prevent popup from going off-screen
        Rect visible = new Rect();
        anchor.getWindowVisibleDisplayFrame(visible);

        final float density = context.getResources().getDisplayMetrics().density;
        int margin = (int) (8 * density);
        int gap = (int) (ANCHOR_GAP_DP * density);

        // Calculate horizontal position (centered above the key)
        int popupX = anchorLeft + (anchorWidth - popupWidth) / 2;
        // Constrain to visible area with margins
        popupX = Math.max(visible.left + margin, Math.min(popupX, visible.right - popupWidth - margin));

        // Calculate vertical position.
        // Default: just above the pressed key.
        int targetY = anchorTop - popupHeight - gap;

        // Preferred: float the bubble just above the keyboard panel (over the video area),
        // so it is far from the finger and never hidden behind neighbouring keys.
        View keyboardRoot = findKeyboardRoot(anchor);
        if (keyboardRoot != null) {
            int[] kbLocation = new int[2];
            keyboardRoot.getLocationOnScreen(kbLocation);
            int kbTop = kbLocation[1];
            // Only lift when the keyboard panel starts below the top of the visible area
            // and the anchor actually lives inside it (not above it).
            if (kbTop > visible.top && kbTop <= anchorTop + anchorHeight) {
                int liftedY = kbTop - popupHeight - (int) (KEYBOARD_LIFT_DP * density);
                targetY = Math.min(targetY, liftedY);
            }
        } else {
            // No keyboard container in this view hierarchy: lift well clear of the key anyway
            targetY = Math.min(targetY, anchorTop - popupHeight - (int) (FALLBACK_LIFT_DP * density));
        }

        int popupY;
        if (targetY >= visible.top + margin) {
            popupY = targetY;
        } else {
            // Not enough room above: pin to the top of the visible area instead of
            // dropping the bubble back down under the finger.
            popupY = visible.top + margin;
        }

        if (popupWindow.isShowing()) {
            popupWindow.update(popupX, popupY, popupWidth, popupHeight);
        } else {
            try {
                popupWindow.showAtLocation(anchor, Gravity.NO_GRAVITY, popupX, popupY);
            } catch (Exception e) {
                // Ignore display exceptions (e.g., anchor detached from window)
            }
        }
    }

    /**
     * Find the keyboard panel that hosts the anchor: the portrait module root or the
     * landscape keyboard overlay. Used to float the bubble above the whole keyboard.
     */
    private View findKeyboardRoot(View anchor) {
        View v = anchor;
        while (v != null) {
            int id = v.getId();
            if (id == R.id.keyboard_module_root || id == R.id.KeyBoard_View) {
                return v;
            }
            ViewParent parent = v.getParent();
            v = (parent instanceof View) ? (View) parent : null;
        }
        return null;
    }

    /**
     * Hide the bubble after a short linger (called on key release), so quick taps
     * remain readable instead of flashing for a few milliseconds.
     */
    public void dismiss() {
        if (popupWindow == null || !popupWindow.isShowing()) {
            return;
        }
        handler.removeCallbacks(hideRunnable);
        handler.postDelayed(hideRunnable, DISMISS_LINGER_MS);
    }

    /**
     * Hide the bubble immediately (e.g. when a popup takes over or the keyboard closes).
     */
    public void dismissNow() {
        handler.removeCallbacks(hideRunnable);
        hideNow();
    }

    private void hideNow() {
        if (popupWindow != null && popupWindow.isShowing()) {
            try {
                popupWindow.dismiss();
            } catch (Exception e) {
                // Ignore
            }
        }
    }
}
