/**
* @Title: KeyBoardOpacity
* @Package com.openterface.AOS.KeyBoardClick
* @Description:
 * ========================================================================== *
 *                                                                            *
 *    This file is part of the Openterface Mini KVM App Android version       *
 *                                                                            *
 *    Copyright (C) 2024   <info@openterface.com>                             *
 *                                                                            *
 *    This program is free software: you can redistribute it and/or modify    *
 *    it under the terms of the GNU General Public License as published by    *
 *    the Free Software Foundation version 3.                                 *
 *                                                                            *
 *    This program is distributed in the hope that it will be useful, but     *
 *    WITHOUT ANY WARRANTY; without even the implied warranty of              *
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU        *
 *    General Public License for more details.                                *
 *                                                                            *
 *    You should have received a copy of the GNU General Public License       *
 *    along with this program. If not, see <http://www.gnu.org/licenses/>.    *
 *                                                                            *
 * ========================================================================== *
*/
package com.openterface.AOS.KeyBoardClick;

import android.app.AlertDialog;
import android.content.Context;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.openterface.AOS.R;
import com.openterface.AOS.activity.MainActivity;

public class KeyBoardOpacity {
    private static final String PREF_KEY = "keyboard_opacity";
    private static final int DEFAULT_OPACITY = 100;

    private final ImageButton KeyBoard_Opacity;
    private final View keyBoardView;
    private final android.content.SharedPreferences prefs;
    private final MainActivity activity;

    public KeyBoardOpacity(MainActivity activity) {
        KeyBoard_Opacity = activity.findViewById(R.id.KeyBoard_Opacity);
        keyBoardView = activity.findViewById(R.id.KeyBoard_View);
        prefs = activity.getPreferences(Context.MODE_PRIVATE);
        this.activity = activity;
    }

    /**
     * Constructor for portrait module where views are in the module view.
     */
    public KeyBoardOpacity(MainActivity activity, View rootView) {
        KeyBoard_Opacity = rootView.findViewById(R.id.KeyBoard_Opacity);
        keyBoardView = rootView; // Use the module root view for opacity
        prefs = activity.getPreferences(Context.MODE_PRIVATE);
        this.activity = activity;
    }

    public void setOpacityButtonClick() {
        if (KeyBoard_Opacity != null) {
            KeyBoard_Opacity.setOnClickListener(v -> showOpacityDialog());
        }
    }

    private void showOpacityDialog() {
        // Use the Activity as the dialog context: the keyboard views can be inflated with a
        // non-Activity context (notably the landscape keyboard overlay), which has no window
        // token and makes AlertDialog.show() throw BadTokenException.
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        int currentOpacity = prefs.getInt(PREF_KEY, DEFAULT_OPACITY);
        int currentTouchPadOpacity = prefs.getInt("touchpad_opacity", DEFAULT_OPACITY);

        View dialogView = View.inflate(activity, R.layout.dialog_opacity, null);
        SeekBar seekBar = dialogView.findViewById(R.id.opacity_seekbar);
        TextView opacityText = dialogView.findViewById(R.id.opacity_text);

        seekBar.setProgress(currentOpacity);
        opacityText.setText(currentOpacity + "%");

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                opacityText.setText(progress + "%");
                keyBoardView.setAlpha(progress / 100f);
            }
            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                prefs.edit().putInt(PREF_KEY, seekBar.getProgress()).apply();
            }
        });

        // Add TouchPad opacity SeekBar
        SeekBar touchPadSeekBar = dialogView.findViewById(R.id.touchpad_opacity_seekbar);
        TextView touchPadOpacityText = dialogView.findViewById(R.id.touchpad_opacity_text);
        if (touchPadSeekBar != null && touchPadOpacityText != null) {
            touchPadSeekBar.setProgress(currentTouchPadOpacity);
            touchPadOpacityText.setText(currentTouchPadOpacity + "%");
            touchPadSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    touchPadOpacityText.setText(progress + "%");
                    if (activity != null) {
                        activity.setTouchPadOpacity(progress);
                    }
                }
                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    prefs.edit().putInt("touchpad_opacity", seekBar.getProgress()).apply();
                }
            });
        }

        new AlertDialog.Builder(activity)
                .setTitle(R.string.keyboard_opacity_title)
                .setView(dialogView)
                .setPositiveButton(R.string.ok_button, null)
                .show();
    }

    /**
     * Restore the saved keyboard opacity.
     */
    public void restoreOpacity() {
        int savedOpacity = prefs.getInt(PREF_KEY, DEFAULT_OPACITY);
        keyBoardView.setAlpha(savedOpacity / 100f);
        // Restore TouchPad opacity too
        if (activity != null) {
            activity.restoreTouchPadOpacity();
        }
    }
}