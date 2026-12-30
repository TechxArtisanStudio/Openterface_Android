/**
* @Title: KeyBoardSystem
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

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import com.openterface.AOS.R;
import com.openterface.AOS.activity.MainActivity;
import com.openterface.AOS.model.CharacterAlternates;
import com.openterface.AOS.target.HidManager;
// import com.openterface.AOS.target.KeyBoardManager;
import com.openterface.AOS.target.KeyBoardMapping;
import com.openterface.AOS.view.CharacterAlternatesPopup;
import com.openterface.AOS.view.KeyPreviewPopup;
import com.openterface.AOS.manager.TargetOsManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class KeyBoardSystem {
    private static final String TAG = "OP-KB";

    private final Button KeyBoard_ShortCut;
    private final Button KeyBoard_Function;
    private final ImageButton KeyBoard_System;
    private final LinearLayout Fragment_KeyBoard_ShortCut;
    private final LinearLayout Fragment_KeyBoard_Function;
    private final LinearLayout Fragment_KeyBoard_System;
    private final Context context;
    private final Button winButton;  // Reference to Win key for dynamic label updates

    private static boolean KeyBoard_Ctrl_Press_state;
    private static boolean KeyBoard_ShIft_Press_state;
    private static boolean KeyBoard_Alt_Press_state;
    private static boolean KeyBoard_Win_Press_state;
    private static boolean KeyBoard_FN_Press_state;  // FN key toggle state
    private final View[] SystemButtons;

    // USB HID boot-keyboard modifier bits (report byte 0)
    private static final int MOD_BIT_CTRL_LEFT = 0x01;
    private static final int MOD_BIT_SHIFT_LEFT = 0x02;
    private static final int MOD_BIT_ALT_LEFT = 0x04;
    private static final int MOD_BIT_GUI_LEFT = 0x08;
    private static final int MOD_BIT_CTRL_RIGHT = 0x10;
    private static final int MOD_BIT_SHIFT_RIGHT = 0x20;
    private static final int MOD_BIT_ALT_RIGHT = 0x40;
    private static final int MOD_BIT_GUI_RIGHT = 0x80;

    // Sticky chord state.
    //  - activeModifierMask: modifiers currently down on the target (momentary + latched)
    //  - stickyModifierMask: modifiers latched by a long press (or tapped while a chord is active)
    //  - heldKeyNames: regular keys latched into the chord (view id -> HID key name)
    // While a chord is active, tapping a key latches it (tapping it again releases it) and
    // tapping a latched modifier releases everything.
    private static int activeModifierMask = 0;
    private static int stickyModifierMask = 0;
    private static final LinkedHashMap<Integer, String> heldKeyNames = new LinkedHashMap<>();
    private static final Map<Integer, View> heldKeyViews = new HashMap<>();
    private static final Map<Integer, View> modifierViews = new HashMap<>();
    private static final int MAX_HELD_KEYS = 6; // HID boot keyboard report has 6 keycode slots
    private static final long TAP_HOLD_MS = 20;

    // Letter buttons that need case updates when Shift is toggled
    private static final List<Button> letterButtons = new ArrayList<>();
    // The 10 letter buttons in Row 1 (Q-P) for FN layer switching
    private static final List<Button> row1LetterButtons = new ArrayList<>();
    // The 9 letter buttons in Row 2 (A-L) for FN layer hints
    private static final List<Button> row2LetterButtons = new ArrayList<>();
    // The 8 buttons in Row 3 (Z-/) for FN layer hints
    private static final List<Button> row3LetterButtons = new ArrayList<>();
    private static KeyBoardSystem instance;

    private static KeyboardSettingsManager settingsManager;
    private static KeyPreviewPopup keyPreviewPopup;

    private static final Map<String, KeyBoardMapping> languageMappings = new HashMap<>();
    private static KeyBoardMapping currentMapping;
    private static String currentLanguage = "us";

    public KeyBoardSystem(View rootView) {
        instance = this;
        // Release any chord left over from a previous keyboard instance (e.g. rotation)
        if (isChordActive() || activeModifierMask != 0) {
            releaseAllChord();
        }
        modifierViews.clear();
        heldKeyViews.clear();
        Fragment_KeyBoard_ShortCut = rootView.findViewById(R.id.Fragment_KeyBoard_ShortCut);
        Fragment_KeyBoard_Function = rootView.findViewById(R.id.Fragment_KeyBoard_Function);
        Fragment_KeyBoard_System = rootView.findViewById(R.id.Fragment_KeyBoard_System);

        KeyBoard_ShortCut = rootView.findViewById(R.id.KeyBoard_ShortCut);
        KeyBoard_Function = rootView.findViewById(R.id.KeyBoard_Function);
        KeyBoard_System = rootView.findViewById(R.id.KeyBoard_System);
        this.context = rootView.getContext();

        // Letter buttons for case switching
        Button[] letters = new Button[]{
                rootView.findViewById(R.id.Q_Button), rootView.findViewById(R.id.W_Button),
                rootView.findViewById(R.id.E_Button), rootView.findViewById(R.id.R_Button),
                rootView.findViewById(R.id.T_Button), rootView.findViewById(R.id.Y_Button),
                rootView.findViewById(R.id.U_Button), rootView.findViewById(R.id.I_Button),
                rootView.findViewById(R.id.O_Button), rootView.findViewById(R.id.P_Button),
                rootView.findViewById(R.id.A_Button), rootView.findViewById(R.id.S_Button),
                rootView.findViewById(R.id.D_Button), rootView.findViewById(R.id.F_Button),
                rootView.findViewById(R.id.G_Button), rootView.findViewById(R.id.H_Button),
                rootView.findViewById(R.id.J_Button), rootView.findViewById(R.id.K_Button),
                rootView.findViewById(R.id.L_Button),
                rootView.findViewById(R.id.Z_Button), rootView.findViewById(R.id.X_Button),
                rootView.findViewById(R.id.C_Button), rootView.findViewById(R.id.V_Button),
                rootView.findViewById(R.id.B_Button), rootView.findViewById(R.id.N_Button),
                rootView.findViewById(R.id.M_Button),
        };
        for (Button b : letters) { if (b != null) letterButtons.add(b); }

        // Row 1 letter buttons (Q-P) for FN layer switching
        Button[] row1Letters = new Button[]{
                rootView.findViewById(R.id.Q_Button), rootView.findViewById(R.id.W_Button),
                rootView.findViewById(R.id.E_Button), rootView.findViewById(R.id.R_Button),
                rootView.findViewById(R.id.T_Button), rootView.findViewById(R.id.Y_Button),
                rootView.findViewById(R.id.U_Button), rootView.findViewById(R.id.I_Button),
                rootView.findViewById(R.id.O_Button), rootView.findViewById(R.id.P_Button),
        };
        for (Button b : row1Letters) { if (b != null) row1LetterButtons.add(b); }

        // Row 2 letter buttons (A-L) for FN layer hints
        Button[] row2Letters = new Button[]{
                rootView.findViewById(R.id.A_Button), rootView.findViewById(R.id.S_Button),
                rootView.findViewById(R.id.D_Button), rootView.findViewById(R.id.F_Button),
                rootView.findViewById(R.id.G_Button), rootView.findViewById(R.id.H_Button),
                rootView.findViewById(R.id.J_Button), rootView.findViewById(R.id.K_Button),
                rootView.findViewById(R.id.L_Button),
        };
        for (Button b : row2Letters) { if (b != null) row2LetterButtons.add(b); }

        // Row 3 letter buttons (Z-/) for FN layer hints
        Button[] row3Letters = new Button[]{
                rootView.findViewById(R.id.Z_Button), rootView.findViewById(R.id.X_Button),
                rootView.findViewById(R.id.C_Button), rootView.findViewById(R.id.V_Button),
                rootView.findViewById(R.id.B_Button), rootView.findViewById(R.id.N_Button),
                rootView.findViewById(R.id.M_Button), rootView.findViewById(R.id.Key_Slash),
        };
        for (Button b : row3Letters) { if (b != null) row3LetterButtons.add(b); }

        SystemButtons = new View[]{
            // Landscape-only number row — null in portrait mode, safely skipped
            rootView.findViewById(R.id.Key_Tilde),
            rootView.findViewById(R.id.One_Sigh_Button),
            rootView.findViewById(R.id.Two_At_Button),
            rootView.findViewById(R.id.Three_Pound_Button),
            rootView.findViewById(R.id.Four_Dollar_Button),
            rootView.findViewById(R.id.Five_Percent_Button),
            rootView.findViewById(R.id.Six_Caret_Button),
            rootView.findViewById(R.id.Seven_Ampersand_Button),
            rootView.findViewById(R.id.Eight_Asterisk_Button),
            rootView.findViewById(R.id.Nine_Left_Parenthesis_Button),
            rootView.findViewById(R.id.Zero_Right_Parenthesis_Button),
            rootView.findViewById(R.id.Key_Minus),
            rootView.findViewById(R.id.Key_Equals),

            // Row 1: Q-P letters (FN layer: 1-0 in portrait)
            rootView.findViewById(R.id.Q_Button),
            rootView.findViewById(R.id.W_Button),
            rootView.findViewById(R.id.E_Button),
            rootView.findViewById(R.id.R_Button),
            rootView.findViewById(R.id.T_Button),
            rootView.findViewById(R.id.Y_Button),
            rootView.findViewById(R.id.U_Button),
            rootView.findViewById(R.id.I_Button),
            rootView.findViewById(R.id.O_Button),
            rootView.findViewById(R.id.P_Button),

            // Row 2: Tab + A-L + [ ] \ + Backspace
            rootView.findViewById(R.id.Key_Tab),
            rootView.findViewById(R.id.A_Button),
            rootView.findViewById(R.id.S_Button),
            rootView.findViewById(R.id.D_Button),
            rootView.findViewById(R.id.F_Button),
            rootView.findViewById(R.id.G_Button),
            rootView.findViewById(R.id.H_Button),
            rootView.findViewById(R.id.J_Button),
            rootView.findViewById(R.id.K_Button),
            rootView.findViewById(R.id.L_Button),
            rootView.findViewById(R.id.Key_LeftBracket),
            rootView.findViewById(R.id.Key_RightBracket),
            rootView.findViewById(R.id.Key_Backslash),
            rootView.findViewById(R.id.Key_Backspace),

            // Row 3: Caps + ; ' + Shift + Z-M + , . / + RightShift + Enter
            rootView.findViewById(R.id.Key_Caps),
            rootView.findViewById(R.id.Key_Semicolon),
            rootView.findViewById(R.id.Key_Apostrophe),
            rootView.findViewById(R.id.Key_LeftShift),
            rootView.findViewById(R.id.Z_Button),
            rootView.findViewById(R.id.X_Button),
            rootView.findViewById(R.id.C_Button),
            rootView.findViewById(R.id.V_Button),
            rootView.findViewById(R.id.B_Button),
            rootView.findViewById(R.id.N_Button),
            rootView.findViewById(R.id.M_Button),
            rootView.findViewById(R.id.Key_Comma),
            rootView.findViewById(R.id.Key_Period),
            rootView.findViewById(R.id.Key_Slash),
            rootView.findViewById(R.id.Key_RightShift),
            rootView.findViewById(R.id.Enter_Button),

            // Row 4: Modifiers + arrows
            rootView.findViewById(R.id.Key_FN),
            rootView.findViewById(R.id.Key_Ctrl),
            rootView.findViewById(R.id.Space_Button),
            rootView.findViewById(R.id.Key_Alt),
            rootView.findViewById(R.id.Key_Win),
            // Portrait-only bottom-row Esc / Del (null in landscape, safely skipped)
            rootView.findViewById(R.id.Key_Esc),
            rootView.findViewById(R.id.Key_Del),
            rootView.findViewById(R.id.Key_AltGr),
            rootView.findViewById(R.id.Key_CtrlGr),
            rootView.findViewById(R.id.Key_Up),
            rootView.findViewById(R.id.Key_Down),
            rootView.findViewById(R.id.Key_Left),
            rootView.findViewById(R.id.Key_Right),
        };

        languageMappings.put("us", new KeyMapConfig_Us());
        languageMappings.put("de", new KeyMapConfig_De());
        currentMapping = languageMappings.get("us");
        winButton = rootView.findViewById(R.id.Key_Win);
        applyTargetOsLabels();
        SystemButtonListeners();

        // Ensure keyboard starts in lowercase mode (fix initialization issue)
        KeyBoard_ShIft_Press_state = false;
        KeyBoard_FN_Press_state = false;
        refreshLetterButtons();
    }

    /**
     * Get the shared instance for external modifier buttons to call.
     */
    public static KeyBoardSystem getInstance() { return instance; }

    /**
     * Get the Win button reference for external label updates.
     */
    public Button getWinButton() { return winButton; }

    /**
     * Update Win key label based on Target OS setting.
     * macOS: "Cmd", Windows: "Win", Linux: "Super"
     */
    public void applyTargetOsLabels() {
        if (winButton == null) return;
        TargetOsManager manager = TargetOsManager.getInstance();
        TargetOsManager.TargetOS os = manager.getCurrentOs();
        winButton.setText(os.getKeyLabel());
        Log.d(TAG, "Applied Target OS: " + os.getName() + ", Win label: " + os.getKeyLabel());
    }

    /**
     * Refresh Row 1 buttons based on FN state.
     * When FN is active, show 1-0; otherwise show letters Q-P.
     */
    public static void refreshRow1Buttons() {
        if (instance == null) return;

        String[] fnLabels = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"};
        String[] letterLabels = {"Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"};

        for (int i = 0; i < row1LetterButtons.size() && i < 10; i++) {
            Button btn = row1LetterButtons.get(i);
            if (btn != null) {
                if (KeyBoard_FN_Press_state) {
                    btn.setText(fnLabels[i]);
                } else {
                    // Apply shift state for letters
                    btn.setText(KeyBoard_ShIft_Press_state ? letterLabels[i] : letterLabels[i].toLowerCase());
                }
            }
        }
    }

    /**
     * Refresh all letter button labels based on current Shift and FN state.
     * Called when Shift or FN is pressed/released/locked.
     */
    public static void refreshLetterButtons() {
        if (instance == null || currentMapping == null) return;

        // FN layer mappings for display
        Map<Integer, String> fnDisplayMap = new HashMap<>();
        fnDisplayMap.putAll(fnRow1Map);
        fnDisplayMap.putAll(fnRow2Map);
        fnDisplayMap.putAll(fnRow3Map);

        for (Button btn : letterButtons) {
            int id = btn.getId();

            if (KeyBoard_FN_Press_state && fnDisplayMap.containsKey(id)) {
                // When FN is activated, display function key label
                btn.setText(fnDisplayMap.get(id));
            } else {
                // Normal mode displays letters (affected by Shift)
                String[] mapping = currentMapping.getKeyMappings().get(id);
                if (mapping != null) {
                    btn.setText(KeyBoard_ShIft_Press_state ? mapping[1] : mapping[0]);
                }
            }
        }
    }

    /**
     * Apply pressed visual feedback to a view.
     */
    public static void setButtonPressed(View v, boolean pressed) {
        if (pressed) {
            v.setBackgroundResource(R.drawable.press_button_background);
        } else {
            v.setBackgroundResource(R.drawable.nopress_button_background);
        }
    }

    public static void KeyBoard_Ctrl_Press(Boolean KeyBoard_Ctrl_Press){
        KeyBoard_Ctrl_Press_state = KeyBoard_Ctrl_Press;
    }

    public static void KeyBoard_ShIft_Press(Boolean KeyBoard_ShIft_Press){
        KeyBoard_ShIft_Press_state = KeyBoard_ShIft_Press;
        refreshLetterButtons();
    }

    public static void KeyBoard_Alt_Press(Boolean KeyBoard_Alt_Press){
        KeyBoard_Alt_Press_state = KeyBoard_Alt_Press;
    }

    public static void KeyBoard_Win_Press(Boolean KeyBoard_Win_Press){
        KeyBoard_Win_Press_state = KeyBoard_Win_Press;
    }

    public static void KeyBoard_FN_Press(Boolean KeyBoard_FN_Press){
        KeyBoard_FN_Press_state = KeyBoard_FN_Press;
        refreshLetterButtons();
    }

    public static boolean isFnActive() {
        return KeyBoard_FN_Press_state;
    }

    public static void setKeyboardLanguage(String language) {
        currentLanguage = language;
        currentMapping = languageMappings.get(language);
        if (currentMapping == null) {
            currentLanguage = "us";
            currentMapping = languageMappings.get("us");
        }
    }

    /**
     * Set the KeyPreviewPopup for bubble hints on all key presses.
     */
    public static void setKeyPreviewPopup(KeyPreviewPopup popup) {
        keyPreviewPopup = popup;
    }

    /**
     * Set the KeyboardSettingsManager for sound/vibration feedback.
     */
    public static void setSettingsManager(KeyboardSettingsManager manager) {
        settingsManager = manager;
    }

    /**
     * Play key feedback sound and vibration if enabled.
     */
    public static void playKeyFeedback(View v) {
        if (settingsManager != null) {
            settingsManager.playKeySound();
            settingsManager.vibrate(v);
        }
    }

    /**
     * Show key preview bubble hint for the given key label.
     */
    private static void showKeyPreview(View anchor, String label) {
        if (keyPreviewPopup != null && anchor != null && label != null && !label.isEmpty()) {
            keyPreviewPopup.show(anchor, label);
        }
    }

    private void SystemButtonListeners() {
        for (View view : SystemButtons) {
            if (view == null) continue;
            final boolean[] isKeyPressed = {false};
            final String keyLabel = getViewLabel(view);

            // Check if this is the FN toggle key
            boolean isFn = isFnView(view);

            // Check if this is a modifier key in the keyboard layout
            boolean isModifier = isModifierView(view);

            if (isFn) {
                // FN key: toggle behavior with visual feedback
                setupFnButton(view);
            } else if (isModifier) {
                // Modifier key: use ModifierKeyHelper for press feedback + long-press toggle
                setupModifierButton(view);
            } else {
                // Regular key: delayed send to support long-press alternates
                // - Short press (tap): send on ACTION_UP
                // - Long press: show alternates, slide-to-select, send on ACTION_UP
                final Handler longPressHandler = new Handler(Looper.getMainLooper());
                final boolean[] longPressFired = {false};
                final boolean[] alternatesShown = {false};

                view.setOnTouchListener((v, event) -> {
                    String systemButtonId = getKey(view.getId());

                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            // Visual feedback: show pressed
                            v.setBackgroundResource(R.drawable.press_button_background);
                            longPressFired[0] = false;
                            alternatesShown[0] = false;

                            // DO NOT send key yet — wait to see if it's a short press or long press
                            // Sound and vibration feedback
                            playKeyFeedback(v);
                            // Bubble hint — read label dynamically so FN layer shows correct label
                            showKeyPreview(v, getViewLabel(v));

                            // Schedule long-press check for alternates popup
                            longPressHandler.postDelayed(() -> {
                                Log.d(TAG, "Long press fired for " + systemButtonId);
                                if (!longPressFired[0]) {
                                    longPressFired[0] = true;

                                    // Check if this key has alternates
                                    Integer hidCode = BUTTON_TO_HID_MAP.get(view.getId());
                                    if (hidCode != null && CharacterAlternates.hasAlternates(hidCode)) {
                                        List<String> alternates = CharacterAlternates.getAlternates(hidCode);
                                        Log.d(TAG, "Alternates: " + alternates);

                                        // Dismiss normal key preview right away (alternates popup takes over)
                                        if (keyPreviewPopup != null) {
                                            keyPreviewPopup.dismissNow();
                                        }

                                        // Show alternates popup with swipe-to-select
                                        if (alternatesPopup != null) {
                                            alternatesPopup.show(v, alternates);
                                            alternatesShown[0] = true;
                                            Log.d(TAG, "Alternates popup shown");
                                        }
                                    } else if (isChordActive()) {
                                        // Chord mode: the key is latched/released on ACTION_UP,
                                        // so do not send a press+release here (it would drop the chord).
                                    } else {
                                        // No alternates — send key on long press
                                        handleKeyPress(systemButtonId);
                                        try { Thread.sleep(TAP_HOLD_MS); } catch (InterruptedException ignored) {}
                                        handleKeyRelease();
                                        v.setBackgroundResource(R.drawable.nopress_button_background);
                                    }
                                }
                            }, ALTERNATES_LONG_PRESS_MS);
                            return true;

                        case MotionEvent.ACTION_MOVE:
                            // If alternates popup is showing, forward move events for swipe selection
                            if (alternatesShown[0] && alternatesPopup != null && alternatesPopup.isShowing()) {
                                alternatesPopup.handleMove(event.getRawX(), event.getRawY());
                            }
                            return true;

                        case MotionEvent.ACTION_UP:
                            Log.d(TAG, "ACTION_UP: longPressFired=" + longPressFired[0] + ", alternatesShown=" + alternatesShown[0]);
                            longPressHandler.removeCallbacksAndMessages(null);

                            if (alternatesShown[0]) {
                                // Long press with alternates popup showing
                                // Confirm the selected character and send it
                                if (alternatesPopup != null && alternatesPopup.isShowing()) {
                                    String selected = alternatesPopup.getSelectedCharacter();
                                    Log.d(TAG, "Selected character: " + selected);
                                    if (selected != null && !selected.isEmpty()) {
                                        sendAlternateCharacter(selected);
                                    }
                                    alternatesPopup.dismiss();
                                }
                                v.setBackgroundResource(heldKeyNames.containsKey(view.getId())
                                        ? R.drawable.press_button_background
                                        : R.drawable.nopress_button_background);
                            } else if (!longPressFired[0]) {
                                if (isChordActive()) {
                                    // Sticky chord mode: tap latches the key; tap again releases it
                                    toggleHeldKey(v, systemButtonId);
                                    if (keyPreviewPopup != null) {
                                        keyPreviewPopup.dismiss();
                                    }
                                } else {
                                    // Short press — send key now, then release
                                    handleKeyPress(systemButtonId);
                                    try { Thread.sleep(TAP_HOLD_MS); } catch (InterruptedException ignored) {}
                                    handleKeyRelease();
                                    // Restore visual
                                    v.setBackgroundResource(R.drawable.nopress_button_background);
                                    // Dismiss the key preview bubble
                                    if (keyPreviewPopup != null) {
                                        keyPreviewPopup.dismiss();
                                    }
                                }
                            } else {
                                // Long press fired but no alternates (or chord mode where the
                                // toggle was skipped): keep the held highlight if still latched
                                v.setBackgroundResource(heldKeyNames.containsKey(view.getId())
                                        ? R.drawable.press_button_background
                                        : R.drawable.nopress_button_background);
                            }
                            return true;

                        case MotionEvent.ACTION_CANCEL:
                            Log.d(TAG, "ACTION_CANCEL: longPressFired=" + longPressFired[0] + ", alternatesShown=" + alternatesShown[0]);
                            longPressHandler.removeCallbacksAndMessages(null);
                            if (alternatesShown[0] && alternatesPopup != null && alternatesPopup.isShowing()) {
                                alternatesPopup.dismiss();
                            }
                            if (keyPreviewPopup != null) {
                                keyPreviewPopup.dismissNow();
                            }
                            v.setBackgroundResource(heldKeyNames.containsKey(view.getId())
                                    ? R.drawable.press_button_background
                                    : R.drawable.nopress_button_background);
                            return true;
                    }
                    return false;
                });
            }
        }
    }

    /**
     * Get the display label for a keyboard key view.
     */
    private String getViewLabel(View v) {
        if (v instanceof Button) {
            CharSequence text = ((Button) v).getText();
            return text != null ? text.toString() : "";
        }
        if (v instanceof ImageButton) {
            int id = v.getId();
            if (id == R.id.Key_Backspace) return "⌫";
            if (id == R.id.Enter_Button) return "↵";
            if (id == R.id.Space_Button) return "␣";
            if (id == R.id.Key_Up) return "↑";
            if (id == R.id.Key_Down) return "↓";
            if (id == R.id.Key_Left) return "←";
            if (id == R.id.Key_Right) return "→";
            return "";
        }
        return "";
    }

    /**
     * Check if a view is a modifier key (Ctrl, Alt, Win, Shift) in the keyboard layout.
     */
    private boolean isModifierView(View v) {
        int id = v.getId();
        return id == R.id.Key_Ctrl || id == R.id.Key_CtrlGr || id == R.id.Key_Win ||
               id == R.id.Key_Alt || id == R.id.Key_AltGr ||
               id == R.id.Key_LeftShift || id == R.id.Key_RightShift;
    }

    /**
     * Check if a view is the FN toggle key.
     */
    private boolean isFnView(View v) {
        return v.getId() == R.id.Key_FN;
    }

    /**
     * Get display label for a modifier key by its view ID.
     */
    private String getModifierLabel(int id) {
        if (id == R.id.Key_Ctrl || id == R.id.Key_CtrlGr) return "Ctrl";
        if (id == R.id.Key_Win) return "Win";
        if (id == R.id.Key_Alt || id == R.id.Key_AltGr) return "Alt";
        if (id == R.id.Key_LeftShift || id == R.id.Key_RightShift) return "Shift";
        return "";
    }

    /**
     * Set up the FN toggle key button.
     * Tap to toggle FN mode on/off with visual highlight.
     */
    private void setupFnButton(View v) {
        final boolean[] isFnActive = {KeyBoard_FN_Press_state};
        final String fnLabel = "FN";

        // Initial visual state if FN is already active
        if (isFnActive[0]) {
            v.setBackgroundResource(R.drawable.press_button_background);
        }

        v.setOnTouchListener((view, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    playKeyFeedback(view);
                    showKeyPreview(view, fnLabel);
                    return true;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (keyPreviewPopup != null) {
                        keyPreviewPopup.dismiss();
                    }
                    // Toggle FN state
                    isFnActive[0] = !isFnActive[0];
                    KeyBoard_FN_Press(isFnActive[0]);

                    // Update visual state
                    if (isFnActive[0]) {
                        view.setBackgroundResource(R.drawable.press_button_background);
                    } else {
                        view.setBackgroundResource(R.drawable.nopress_button_background);
                    }
                    return true;
            }
            return false;
        });
    }

    /**
     * Set up a modifier key button (Ctrl/Alt/Shift/Win and right-hand variants).
     *
     *  - Tap and release: momentary hold, like a hardware modifier.
     *  - Long press (500ms): latch the modifier so it stays held after lifting the
     *    finger, entering sticky chord mode.
     *  - While a chord is active: tapping another modifier adds it to the chord.
     *  - Tapping a latched modifier again releases every latched modifier and key.
     */
    private void setupModifierButton(View v) {
        final int bit = modifierBitForView(v.getId());
        final String modLabel = getModifierLabel(v.getId());
        final Handler longPressHandler = new Handler(Looper.getMainLooper());
        final boolean[] latchedThisGesture = {false};
        modifierViews.put(v.getId(), v);
        v.setBackgroundResource((stickyModifierMask & bit) != 0
                ? R.drawable.press_button_background
                : R.drawable.nopress_button_background);

        v.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    final boolean alreadyLatched = (stickyModifierMask & bit) != 0;
                    longPressHandler.removeCallbacksAndMessages(null);
                    latchedThisGesture[0] = false;
                    view.setBackgroundResource(R.drawable.press_button_background);
                    playKeyFeedback(view);
                    showKeyPreview(view, alreadyLatched ? getChordLabel() : modLabel);

                    if (alreadyLatched) {
                        // Tap on a latched modifier ends the chord on ACTION_UP
                        return true;
                    }
                    if (isChordActive()) {
                        // Chord mode: tapping a modifier adds it to the held chord
                        latchModifier(view, bit, modLabel);
                        latchedThisGesture[0] = true;
                        return true;
                    }
                    // Momentary press: modifier is down while the finger stays on the key
                    activeModifierMask |= bit;
                    syncModifierStatesFromMask();
                    sendChordReport();
                    longPressHandler.postDelayed(() -> {
                        if ((stickyModifierMask & bit) == 0) {
                            latchModifier(view, bit, modLabel);
                            latchedThisGesture[0] = true;
                        }
                    }, LONG_PRESS_MS);
                    return true;
                }

                case MotionEvent.ACTION_UP: {
                    longPressHandler.removeCallbacksAndMessages(null);
                    if (keyPreviewPopup != null) {
                        keyPreviewPopup.dismiss();
                    }
                    if ((stickyModifierMask & bit) != 0) {
                        if (!latchedThisGesture[0]) {
                            // Second tap on an already latched modifier: release all keys/modifiers
                            releaseAllChord();
                        }
                        // Otherwise the modifier was latched during this gesture: stays held
                        return true;
                    }
                    // Not latched: release the momentary modifier
                    activeModifierMask &= ~bit;
                    syncModifierStatesFromMask();
                    view.setBackgroundResource(R.drawable.nopress_button_background);
                    sendChordReport();
                    return true;
                }

                case MotionEvent.ACTION_CANCEL: {
                    longPressHandler.removeCallbacksAndMessages(null);
                    if (keyPreviewPopup != null) {
                        keyPreviewPopup.dismiss();
                    }
                    if ((stickyModifierMask & bit) != 0) {
                        return true; // keep the latched highlight
                    }
                    activeModifierMask &= ~bit;
                    syncModifierStatesFromMask();
                    view.setBackgroundResource(R.drawable.nopress_button_background);
                    sendChordReport();
                    return true;
                }
            }
            return false;
        });
    }

    private static final long LONG_PRESS_MS = 500;

    private static int modifierBitForView(int id) {
        if (id == R.id.Key_Ctrl) return MOD_BIT_CTRL_LEFT;
        if (id == R.id.Key_CtrlGr) return MOD_BIT_CTRL_RIGHT;
        if (id == R.id.Key_Alt) return MOD_BIT_ALT_LEFT;
        if (id == R.id.Key_AltGr) return MOD_BIT_ALT_RIGHT;
        if (id == R.id.Key_Win) return MOD_BIT_GUI_LEFT;
        if (id == R.id.Key_LeftShift) return MOD_BIT_SHIFT_LEFT;
        if (id == R.id.Key_RightShift) return MOD_BIT_SHIFT_RIGHT;
        return 0;
    }

    /**
     * Latch a modifier into the chord: it stays held after the finger lifts and its
     * key stays highlighted until the chord is ended.
     */
    private void latchModifier(View v, int bit, String label) {
        stickyModifierMask |= bit;
        activeModifierMask |= bit;
        syncModifierStatesFromMask();
        v.setBackgroundResource(R.drawable.press_button_background);
        sendChordReport();
        showKeyPreview(v, getChordLabel());
        Log.d(TAG, "🔒 Modifier latched: " + label + " (sticky=0x" + String.format("%02X", stickyModifierMask) + ")");
    }

    /**
     * Toggle a regular key's held state while a chord is active.
     * First tap latches the key (stays pressed on the target); tapping it again releases it.
     */
    public static void toggleHeldKey(View v, String keyName) {
        if (v == null || keyName == null || keyName.isEmpty()) return;
        int id = v.getId();
        if (heldKeyNames.containsKey(id)) {
            heldKeyNames.remove(id);
            heldKeyViews.remove(id);
            v.setBackgroundResource(R.drawable.nopress_button_background);
            Log.d(TAG, "🔓 Held key released: " + keyName);
        } else {
            if (heldKeyNames.size() >= MAX_HELD_KEYS) {
                Log.w(TAG, "Cannot hold more than " + MAX_HELD_KEYS + " keys in one chord");
                v.setBackgroundResource(R.drawable.nopress_button_background);
                return;
            }
            heldKeyNames.put(id, keyName);
            heldKeyViews.put(id, v);
            v.setBackgroundResource(R.drawable.press_button_background);
            Log.d(TAG, "🔒 Held key latched: " + keyName);
        }
        sendChordReport();
        showKeyPreview(v, getChordLabel());
    }

    /**
     * Human-readable label for the currently latched sticky chord, e.g. "Ctrl + X + Y".
     * Empty when no chord is active.
     */
    public static String getChordLabel() {
        if (!isChordActive()) return "";
        StringBuilder sb = new StringBuilder();
        if ((stickyModifierMask & (MOD_BIT_CTRL_LEFT | MOD_BIT_CTRL_RIGHT)) != 0) appendChordPart(sb, "Ctrl");
        if ((stickyModifierMask & (MOD_BIT_SHIFT_LEFT | MOD_BIT_SHIFT_RIGHT)) != 0) appendChordPart(sb, "Shift");
        if ((stickyModifierMask & (MOD_BIT_ALT_LEFT | MOD_BIT_ALT_RIGHT)) != 0) appendChordPart(sb, "Alt");
        if ((stickyModifierMask & (MOD_BIT_GUI_LEFT | MOD_BIT_GUI_RIGHT)) != 0) appendChordPart(sb, "Win");
        for (String keyName : heldKeyNames.values()) {
            appendChordPart(sb, displayKeyName(keyName));
        }
        return sb.toString();
    }

    private static void appendChordPart(StringBuilder sb, String part) {
        if (part == null || part.isEmpty()) return;
        if (sb.length() > 0) sb.append(" + ");
        sb.append(part);
    }

    private static String displayKeyName(String keyName) {
        if (keyName == null) return "";
        if (keyName.length() == 1) return keyName.toUpperCase();
        switch (keyName) {
            case "Delete": return "DEL";
            case "Esc": return "Esc";
            case "SPACE": return "Space";
            case "BACK": return "⌫";
            case "ENTER": return "↵";
            case "TAB": return "Tab";
            default: return keyName;
        }
    }

    /**
     * True when sticky chord mode is active: at least one modifier is latched or
     * at least one regular key is held.
     */
    public static boolean isChordActive() {
        return stickyModifierMask != 0 || !heldKeyNames.isEmpty();
    }

    private static String[] heldKeyNamesArray() {
        return heldKeyNames.values().toArray(new String[0]);
    }

    /**
     * Modifier mask to send in a report: on-screen state plus any modifiers held by
     * the legacy overlay buttons (which only update the static *_Press_state flags).
     */
    private static int effectiveModifierMask() {
        int mask = activeModifierMask;
        if ((mask & (MOD_BIT_CTRL_LEFT | MOD_BIT_CTRL_RIGHT)) == 0 && KeyBoard_Ctrl_Press_state) {
            mask |= MOD_BIT_CTRL_LEFT;
        }
        if ((mask & (MOD_BIT_SHIFT_LEFT | MOD_BIT_SHIFT_RIGHT)) == 0 && KeyBoard_ShIft_Press_state) {
            mask |= MOD_BIT_SHIFT_LEFT;
        }
        if ((mask & (MOD_BIT_ALT_LEFT | MOD_BIT_ALT_RIGHT)) == 0 && KeyBoard_Alt_Press_state) {
            mask |= MOD_BIT_ALT_LEFT;
        }
        if ((mask & (MOD_BIT_GUI_LEFT | MOD_BIT_GUI_RIGHT)) == 0 && KeyBoard_Win_Press_state) {
            mask |= MOD_BIT_GUI_LEFT;
        }
        return mask;
    }

    /**
     * Send the current chord snapshot: modifier mask + every held key.
     * With no modifiers and no held keys this is a full release report.
     */
    public static void sendChordReport() {
        HidManager.sendKeyBoardReport(effectiveModifierMask(), heldKeyNamesArray());
    }

    /**
     * Derive the legacy boolean modifier flags (used by KeyBoardFunction and the
     * letter case display) from the active modifier bitmask.
     */
    private static void syncModifierStatesFromMask() {
        boolean ctrl = (activeModifierMask & (MOD_BIT_CTRL_LEFT | MOD_BIT_CTRL_RIGHT)) != 0;
        boolean shift = (activeModifierMask & (MOD_BIT_SHIFT_LEFT | MOD_BIT_SHIFT_RIGHT)) != 0;
        boolean alt = (activeModifierMask & (MOD_BIT_ALT_LEFT | MOD_BIT_ALT_RIGHT)) != 0;
        boolean win = (activeModifierMask & (MOD_BIT_GUI_LEFT | MOD_BIT_GUI_RIGHT)) != 0;

        KeyBoard_Ctrl_Press_state = ctrl;
        KeyBoard_Alt_Press_state = alt;
        KeyBoard_Win_Press_state = win;
        KeyBoard_ShIft_Press_state = shift;

        KeyBoardFunction.KeyBoard_Ctrl_Press(ctrl);
        KeyBoardFunction.KeyBoard_ShIft_Press(shift);
        KeyBoardFunction.KeyBoard_Alt_Press(alt);
        KeyBoardFunction.KeyBoard_Win_Press(win);
        refreshLetterButtons();
    }

    /**
     * Release every latched modifier and held key and clear all highlights.
     * Sends a single empty report, which releases everything on the target.
     */
    public static void releaseAllChord() {
        boolean hadState = stickyModifierMask != 0 || activeModifierMask != 0 || !heldKeyNames.isEmpty();
        if (!hadState) return;

        stickyModifierMask = 0;
        activeModifierMask = 0;
        heldKeyNames.clear();

        for (View v : modifierViews.values()) {
            if (v != null) v.setBackgroundResource(R.drawable.nopress_button_background);
        }
        for (View v : heldKeyViews.values()) {
            if (v != null) v.setBackgroundResource(R.drawable.nopress_button_background);
        }
        heldKeyViews.clear();
        syncModifierStatesFromMask();
        if (keyPreviewPopup != null) keyPreviewPopup.dismissNow();
        HidManager.sendKeyBoardReport(0, new String[0]);
        Log.d(TAG, "🧹 releaseAllChord: all held modifiers and keys released");
    }

    /**
     * Map Row 1 letter buttons (Q-P) to digits 1-0 when FN is active.
     * Reference: KeyCMD CustomKeyboardView.resolveFnMapping()
     */
    private static final Map<Integer, String> fnRow1Map = new HashMap<>();
    static {
        fnRow1Map.put(R.id.Q_Button, "1");
        fnRow1Map.put(R.id.W_Button, "2");
        fnRow1Map.put(R.id.E_Button, "3");
        fnRow1Map.put(R.id.R_Button, "4");
        fnRow1Map.put(R.id.T_Button, "5");
        fnRow1Map.put(R.id.Y_Button, "6");
        fnRow1Map.put(R.id.U_Button, "7");
        fnRow1Map.put(R.id.I_Button, "8");
        fnRow1Map.put(R.id.O_Button, "9");
        fnRow1Map.put(R.id.P_Button, "0");
    }

    /**
     * Map Row 2 letter buttons (A-L) to F1-F9 when FN is active.
     * Only A-L have mappings; other keys in this row (Tab, Backspace) are not affected.
     */
    private static final Map<Integer, String> fnRow2Map = new HashMap<>();
    static {
        fnRow2Map.put(R.id.A_Button, "F1");
        fnRow2Map.put(R.id.S_Button, "F2");
        fnRow2Map.put(R.id.D_Button, "F3");
        fnRow2Map.put(R.id.F_Button, "F4");
        fnRow2Map.put(R.id.G_Button, "F5");
        fnRow2Map.put(R.id.H_Button, "F6");
        fnRow2Map.put(R.id.J_Button, "F7");
        fnRow2Map.put(R.id.K_Button, "F8");
        fnRow2Map.put(R.id.L_Button, "F9");
    }

    /**
     * Map Row 3 letter buttons to F10-F12 when FN is active.
     * Only Z, X, C have FN mappings; V, B, N, M, / have no FN layer mapping.
     */
    private static final Map<Integer, String> fnRow3Map = new HashMap<>();
    static {
        fnRow3Map.put(R.id.Z_Button, "F10");
        fnRow3Map.put(R.id.X_Button, "F11");
        fnRow3Map.put(R.id.C_Button, "F12");
    }

    /**
     * Map button IDs to HID usage codes for CharacterAlternates lookup.
     * HID codes match USB HID Keyboard/Keypad Usage IDs (0x04=A, 0x14=Q, etc.)
     */
    private static final Map<Integer, Integer> BUTTON_TO_HID_MAP = new HashMap<>();
    static {
        // Row 1: Q-P
        BUTTON_TO_HID_MAP.put(R.id.Q_Button, 0x14); // Q
        BUTTON_TO_HID_MAP.put(R.id.W_Button, 0x1A); // W
        BUTTON_TO_HID_MAP.put(R.id.E_Button, 0x08); // E
        BUTTON_TO_HID_MAP.put(R.id.R_Button, 0x15); // R
        BUTTON_TO_HID_MAP.put(R.id.T_Button, 0x17); // T
        BUTTON_TO_HID_MAP.put(R.id.Y_Button, 0x1C); // Y
        BUTTON_TO_HID_MAP.put(R.id.U_Button, 0x18); // U
        BUTTON_TO_HID_MAP.put(R.id.I_Button, 0x0C); // I
        BUTTON_TO_HID_MAP.put(R.id.O_Button, 0x12); // O
        BUTTON_TO_HID_MAP.put(R.id.P_Button, 0x13); // P

        // Row 2: A-L
        BUTTON_TO_HID_MAP.put(R.id.A_Button, 0x04); // A
        BUTTON_TO_HID_MAP.put(R.id.S_Button, 0x16); // S
        BUTTON_TO_HID_MAP.put(R.id.D_Button, 0x07); // D
        BUTTON_TO_HID_MAP.put(R.id.F_Button, 0x09); // F
        BUTTON_TO_HID_MAP.put(R.id.G_Button, 0x0A); // G
        BUTTON_TO_HID_MAP.put(R.id.H_Button, 0x0B); // H
        BUTTON_TO_HID_MAP.put(R.id.J_Button, 0x0D); // J
        BUTTON_TO_HID_MAP.put(R.id.K_Button, 0x0E); // K
        BUTTON_TO_HID_MAP.put(R.id.L_Button, 0x0F); // L

        // Row 3: Z-M, /
        BUTTON_TO_HID_MAP.put(R.id.Z_Button, 0x1D); // Z
        BUTTON_TO_HID_MAP.put(R.id.X_Button, 0x1B); // X
        BUTTON_TO_HID_MAP.put(R.id.C_Button, 0x06); // C
        BUTTON_TO_HID_MAP.put(R.id.V_Button, 0x19); // V
        BUTTON_TO_HID_MAP.put(R.id.B_Button, 0x05); // B
        BUTTON_TO_HID_MAP.put(R.id.N_Button, 0x11); // N
        BUTTON_TO_HID_MAP.put(R.id.M_Button, 0x10); // M
        BUTTON_TO_HID_MAP.put(R.id.Key_Slash, 0x38); // /
    }

    /**
     * Character alternates popup for long-press functionality.
     * Shows alternative characters (e.g., q/Q/1) when user long-presses a letter key.
     */
    private static CharacterAlternatesPopup alternatesPopup;
    private static final long ALTERNATES_LONG_PRESS_MS = 500;

    /**
     * Set the CharacterAlternatesPopup for long-press character selection.
     * Called from MainActivity after KeyBoardSystem is initialized.
     */
    public static void setAlternatesPopup(CharacterAlternatesPopup popup) {
        alternatesPopup = popup;
    }

    /**
     * Check if an id is an FN-layer mapped button.
     */
    private static boolean isFnLayerKey(int systemButtonId) {
        return fnRow1Map.containsKey(systemButtonId)
            || fnRow2Map.containsKey(systemButtonId)
            || fnRow3Map.containsKey(systemButtonId);
    }

    /**
     * Get FN layer mapping for a button.
     */
    private static String getFnLayerKey(int systemButtonId) {
        if (fnRow1Map.containsKey(systemButtonId)) return fnRow1Map.get(systemButtonId);
        if (fnRow2Map.containsKey(systemButtonId)) return fnRow2Map.get(systemButtonId);
        if (fnRow3Map.containsKey(systemButtonId)) return fnRow3Map.get(systemButtonId);
        return null;
    }

    private String getKey(int systemButtonId) {
        // If FN is active and this is an FN-layer key, send the FN mapping
        if (KeyBoard_FN_Press_state && isFnLayerKey(systemButtonId)) {
            return getFnLayerKey(systemButtonId);
        }

        String[] mapping = currentMapping.getKeyMappings().get(systemButtonId);
        if (mapping != null) {
            return KeyBoard_ShIft_Press_state ? mapping[1] : mapping[0];
        }
        return "";
    }

    private void handleShortcut(String System_buttonId) {
        String SystemKeyCtrlPress;
        String SystemKeyShiftPress;
        String SystemKeyAltPress;
        String SystemKeyWinPress;
        if (KeyBoard_Ctrl_Press_state){
            SystemKeyCtrlPress = "Ctrl";
        }else{
            SystemKeyCtrlPress = "ShortCutKeyCtrlNull";
        }

        if (KeyBoard_ShIft_Press_state){
            SystemKeyShiftPress = "Shift";
        }else{
            SystemKeyShiftPress = "ShortCutKeyShiftNull";
        }

        if (KeyBoard_Alt_Press_state){
            SystemKeyAltPress = "Alt";
        }else{
            SystemKeyAltPress = "ShortCutKeyAltNull";
        }

        if (KeyBoard_Win_Press_state){
            SystemKeyWinPress = "Win";
        }else{
            SystemKeyWinPress = "ShortCutKeyWinNull";
        }
        HidManager.sendKeyBoardFunction(SystemKeyCtrlPress, SystemKeyShiftPress, SystemKeyAltPress, SystemKeyWinPress, System_buttonId);
        Log.d(TAG, "Shift State: " + KeyBoard_ShIft_Press_state);

    }

    /**
     * Handle key press event - send a report with current modifiers, held keys, and
     * the newly pressed key. Nothing is auto-released here; the caller sends the
     * matching handleKeyRelease() (or, in chord mode, the key stays latched).
     */
    private void handleKeyPress(String System_buttonId) {
        List<String> keys = new ArrayList<>(heldKeyNames.values());
        keys.add(System_buttonId);
        Log.e(TAG, "🟢 handleKeyPress called for: " + System_buttonId + ", mask=0x"
                + String.format("%02X", effectiveModifierMask()) + ", keys=" + keys);
        HidManager.sendKeyBoardReport(effectiveModifierMask(), keys.toArray(new String[0]));
    }

    /**
     * Handle key release event - release the pressed key while keeping any still-held
     * modifiers and chord keys applied (an empty mask/keys report is a full release).
     */
    private void handleKeyRelease() {
        Log.e(TAG, "🔴 handleKeyRelease called, held keys: " + heldKeyNames.values());
        HidManager.sendKeyBoardReport(effectiveModifierMask(), heldKeyNamesArray());
    }

    /**
     * Send an alternate character (from long-press popup) to HID.
     * Handles uppercase letters by temporarily activating Shift.
     */
    /**
     * Send an alternate character selected from the long-press popup.
     * Maps the character to the correct physical key name + shift state,
     * then sends the key press via handleKeyPress.
     */
    private void sendAlternateCharacter(String character) {
        if (character == null || character.isEmpty()) return;

        char c = character.charAt(0);
        String keyName;
        boolean needsShift = false;

        // Map character to physical key name
        switch (c) {
            // Numbers (no shift)
            case '0': case '1': case '2': case '3': case '4':
            case '5': case '6': case '7': case '8': case '9':
                keyName = String.valueOf(c);
                break;

            // Symbols that require Shift + number key
            case '!': keyName = "1"; needsShift = true; break;
            case '@': keyName = "2"; needsShift = true; break;
            case '#': keyName = "3"; needsShift = true; break;
            case '$': keyName = "4"; needsShift = true; break;
            case '%': keyName = "5"; needsShift = true; break;
            case '^': keyName = "6"; needsShift = true; break;
            case '&': keyName = "7"; needsShift = true; break;
            case '*': keyName = "8"; needsShift = true; break;
            case '(': keyName = "9"; needsShift = true; break;
            case ')': keyName = "0"; needsShift = true; break;

            // Lowercase letters
            case 'a': case 'b': case 'c': case 'd': case 'e':
            case 'f': case 'g': case 'h': case 'i': case 'j':
            case 'k': case 'l': case 'm': case 'n': case 'o':
            case 'p': case 'q': case 'r': case 's': case 't':
            case 'u': case 'v': case 'w': case 'x': case 'y':
            case 'z':
                keyName = String.valueOf(c);
                break;

            // Uppercase letters
            case 'A': case 'B': case 'C': case 'D': case 'E':
            case 'F': case 'G': case 'H': case 'I': case 'J':
            case 'K': case 'L': case 'M': case 'N': case 'O':
            case 'P': case 'Q': case 'R': case 'S': case 'T':
            case 'U': case 'V': case 'W': case 'X': case 'Y':
            case 'Z':
                keyName = String.valueOf(Character.toLowerCase(c));
                needsShift = true;
                break;

            // Other symbols (use their keyboard key)
            case '/': keyName = "/"; break;
            case '?': keyName = "/"; needsShift = true; break;
            case '[': keyName = "["; break;
            case ']': keyName = "]"; break;
            case ';': keyName = ";"; break;
            case ':': keyName = ";"; needsShift = true; break;
            case '\'': keyName = "'"; break;
            case '"': keyName = "'"; needsShift = true; break;
            case ',': keyName = ","; break;
            case '.': keyName = "."; break;
            case '<': keyName = ","; needsShift = true; break;
            case '>': keyName = "."; needsShift = true; break;
            case '\\': keyName = "BACKSLASH"; break;
            case '|': keyName = "BACKSLASH"; needsShift = true; break;
            case '=': keyName = "="; break;
            case '+': keyName = "="; needsShift = true; break;
            case '-': keyName = "-"; break;
            case '_': keyName = "-"; needsShift = true; break;
            case '`': keyName = "`"; break;
            case '~': keyName = "`"; needsShift = true; break;
            case '{': keyName = "["; needsShift = true; break;
            case '}': keyName = "]"; needsShift = true; break;

            // Unicode currency symbols (not available on standard US keyboard)
            // These need special handling - for now we skip them
            case '¥':
            case '£':
            case '€':
                Log.w(TAG, "Currency symbol not supported via HID: " + c);
                return;

            default:
                Log.e(TAG, "No key mapping for character: " + c);
                return;
        }

        // Temporarily add Shift to the active modifier mask if the character needs it
        int originalMask = activeModifierMask;
        boolean shiftAlreadyHeld = (originalMask & (MOD_BIT_SHIFT_LEFT | MOD_BIT_SHIFT_RIGHT)) != 0;
        if (needsShift && !shiftAlreadyHeld) {
            activeModifierMask |= MOD_BIT_SHIFT_LEFT;
            syncModifierStatesFromMask();
        }

        // Send the key press
        handleKeyPress(keyName);

        // Release immediately
        try {
            Thread.sleep(TAP_HOLD_MS);
        } catch (InterruptedException e) {
            e.printStackTrace();
        }
        handleKeyRelease();

        // Restore the modifier mask (drop the temporary Shift) and sync the target
        if (needsShift && !shiftAlreadyHeld) {
            activeModifierMask = originalMask;
            syncModifierStatesFromMask();
            sendChordReport();
        }
    }

    public void setSystemButtonsClickColor(){
        if (KeyBoard_System == null) return;
        KeyBoard_System.setOnClickListener(new View.OnClickListener(){
            @Override
            public void onClick(View v) {
                InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
                imm.hideSoftInputFromWindow(v.getWindowToken(), 0);//close keyboard

                if (Fragment_KeyBoard_System != null && Fragment_KeyBoard_System.getVisibility() == View.VISIBLE){
                    Fragment_KeyBoard_System.setVisibility(View.GONE);
                    KeyBoard_System.setBackgroundResource(R.drawable.nopress_button_background);
                }else if (Fragment_KeyBoard_System != null) {
                    Fragment_KeyBoard_System.setVisibility(View.VISIBLE);
                    KeyBoard_System.setBackgroundResource(R.drawable.press_button_background);
                }

                if (Fragment_KeyBoard_ShortCut != null && Fragment_KeyBoard_ShortCut.getVisibility() == View.VISIBLE) {
                    Fragment_KeyBoard_ShortCut.setVisibility(View.GONE);
                    if (KeyBoard_ShortCut != null) KeyBoard_ShortCut.setBackgroundResource(R.drawable.nopress_button_background);
                }

                if (Fragment_KeyBoard_Function != null && Fragment_KeyBoard_Function.getVisibility() == View.VISIBLE) {
                    Fragment_KeyBoard_Function.setVisibility(View.GONE);
                    if (KeyBoard_Function != null) KeyBoard_Function.setBackgroundResource(R.drawable.nopress_button_background);
                }
            }
        });
    }
}
