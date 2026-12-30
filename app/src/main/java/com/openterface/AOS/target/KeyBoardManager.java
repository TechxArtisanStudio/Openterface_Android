/**
* @Title: KeyBoardManager
* @Package com.openterface.AOS.target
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
package com.openterface.AOS.target;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.widget.Toast;

import com.openterface.AOS.KeyBoardClick.KeyBoardSystem;
import com.openterface.AOS.KeyBoardClick.KeyMapConfig_De;
import com.openterface.AOS.activity.MainActivity;
import com.openterface.AOS.serial.CH9329Function;
import com.openterface.AOS.manager.LocaleManager;
import com.openterface.AOS.serial.UsbDeviceManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class KeyBoardManager {
    private static final String TAG = "OP-KB";

    /**
     * Verbose per-key logging. Keyboard sends happen on every key press, so the
     * trace output stays off unless someone is actively debugging the HID path.
     */
    private static final boolean DEBUG_KEY_LOG = false;
    private static Context context;
    private static Map<Object, String> currentKeyCodeMap;
    private static UsbDeviceManager usbDeviceManager; // Add static reference for enhanced FE0C support

    static {
        currentKeyCodeMap = CH9329MSKBMap.getKeyCodeMap();
    }
    
    /**
     * Set the UsbDeviceManager instance for enhanced device support
     * @param manager UsbDeviceManager instance
     */
    public static void setUsbDeviceManager(UsbDeviceManager manager) {
        usbDeviceManager = manager;
    }

    /**
     * Get the static UsbDeviceManager reference for callers that need
     * device-aware writes (FE0C bulk transfer vs 7523 serial port).
     */
    public static UsbDeviceManager getUsbDeviceManager() {
        return usbDeviceManager;
    }

    public static void setKeyBoardLanguage() {
        // Use the resolved locale from LocaleManager (e.g., "system" -> "ja-rJP")
        String resolvedLocale = LocaleManager.getInstance().getResolvedLocaleCode();
        // Extract the base language (e.g., "de-rDE" -> "de", "ja-rJP" -> "ja")
        String baseLang = resolvedLocale.contains("-r") ?
            resolvedLocale.substring(0, resolvedLocale.indexOf("-r")) :
            resolvedLocale;
        if (baseLang.equals("de")) {
            currentKeyCodeMap = KeyMapConfig_De.getKeyCodeMap();
        } else {
            currentKeyCodeMap = CH9329MSKBMap.getKeyCodeMap();
        }
        Log.d(TAG, "Keyboard layout: " + baseLang);
    }

    /**
     * Get the current key code map (supports language-specific layouts)
     * @return current key code map
     */
    public static Map<Object, String> getCurrentKeyCodeMap() {
        return currentKeyCodeMap;
    }

    public static String getFunctionKey(KeyEvent event, int keyCode) {
        int metaState = event.getMetaState();
        int modifier = 0;

        // Bits match the CH9329 modifier byte: Ctrl, Shift, Alt, Win. Each is
        // assembled independently so that combinations such as Ctrl+Shift keep
        // both bits instead of only the first one matched.
        if ((metaState & KeyEvent.META_CTRL_ON) != 0
                && keyCode != KeyEvent.KEYCODE_CTRL_LEFT && keyCode != KeyEvent.KEYCODE_CTRL_RIGHT) {
            modifier |= 0x01;
        }
        if ((metaState & KeyEvent.META_SHIFT_ON) != 0
                && keyCode != KeyEvent.KEYCODE_SHIFT_LEFT && keyCode != KeyEvent.KEYCODE_SHIFT_RIGHT) {
            modifier |= 0x02;
        }
        if ((metaState & KeyEvent.META_ALT_ON) != 0
                && keyCode != KeyEvent.KEYCODE_ALT_LEFT && keyCode != KeyEvent.KEYCODE_ALT_RIGHT) {
            modifier |= 0x04;
        }
        if ((metaState & KeyEvent.META_META_ON) != 0
                && keyCode != KeyEvent.KEYCODE_META_LEFT && keyCode != KeyEvent.KEYCODE_META_RIGHT) {
            modifier |= 0x08;
        }

        return String.format("%02X", modifier);
    }

    public static String getKeyName(int keyCode) {
        String keyCodeName = KeyEvent.keyCodeToString(keyCode);
        if (keyCodeName.startsWith("KEYCODE_")) {
            return keyCodeName.substring("KEYCODE_".length());
        }
        return null;
    }

    public static void DetectedCharacter(String functionKey, String pressedChar, String targetChars){
        if (targetChars.contains(pressedChar)) {
            if (DEBUG_KEY_LOG) {
                Log.d(TAG, "Detected special character: " + pressedChar);
            }
            sendKeyboardRequest(functionKey, pressedChar);
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    MainActivity.mKeyboardRequestSent = true;
                }
            }, 100);
        }
    }

    /**
     * Enhanced keyboard data sending with FE0C device support
     * @param usbDeviceManager UsbDeviceManager instance for enhanced features
     * @param functionKey modifier keys
     * @param keyName key to send
     * @return true if successful using enhanced method, false if fallback needed
     */
    public static boolean sendKeyBoardDataEnhanced(UsbDeviceManager usbDeviceManager, String functionKey, String keyName) {
        if (usbDeviceManager == null || !usbDeviceManager.isConnected() || keyName == null) {
            Log.w(TAG, "Enhanced keyboard: Invalid parameters - usbDeviceManager=" + (usbDeviceManager != null) + 
                  ", connected=" + (usbDeviceManager != null && usbDeviceManager.isConnected()) + 
                  ", keyName=" + keyName);
            return false;
        }
        
        try {
            if (DEBUG_KEY_LOG) {
                Log.d(TAG, "Enhanced keyboard: functionKey='" + functionKey + "' keyName='" + keyName
                        + "' device=" + (usbDeviceManager.isFE0CDevice() ? "FE0C" : "Other"));
            }

            // Get the individual key code from the mapping
            String keyCode = currentKeyCodeMap.get(keyName);
            if (keyCode == null) {
                Log.w(TAG, "Key '" + keyName + "' not found in mapping");
                if (DEBUG_KEY_LOG) {
                    Log.d(TAG, "Available keys in map: " + currentKeyCodeMap.keySet());
                }
                return false;
            }
            // Build the complete keyboard command like the original method
            String prefix1 = CH9329MSKBMap.getKeyCodeMap().get("prefix1");
            String prefix2 = CH9329MSKBMap.getKeyCodeMap().get("prefix2");
            String address = CH9329MSKBMap.getKeyCodeMap().get("address");
            String cmdKB = CH9329MSKBMap.CmdData().get("CmdKB_HID");
            String dataLen = CH9329MSKBMap.DataLen().get("DataLenKB");
            String dataNull = CH9329MSKBMap.DataNull().get("DataNull");
            
            // Command components are constant per key map and were logged on every
            // key press before; only the assembled frame is worth a trace line.
            String sendKBData = prefix1 + prefix2 + address + cmdKB + dataLen +
                    functionKey + dataNull + keyCode + dataNull + dataNull + dataNull + dataNull + dataNull;

            // Add checksum
            sendKBData = sendKBData + CH9329Function.makeChecksum(sendKBData);

            if (DEBUG_KEY_LOG) {
                Log.d(TAG, "Keyboard frame: " + sendKBData);
            }
            CH9329Function.checkSendLogData(sendKBData);

            byte[] keyboardDataBytes = CH9329Function.hexStringToByteArray(sendKBData);

            boolean result = usbDeviceManager.sendKeyboardCommandFE0C(keyboardDataBytes);
            if (DEBUG_KEY_LOG) {
                Log.d(TAG, "Send result: " + (result ? "SUCCESS" : "FAILED"));
            }
            return result;
            
        } catch (Exception e) {
            Log.e(TAG, "Error in enhanced keyboard sending: " + e.getMessage(), e);
        }
        
        return false;
    }

    public static void sendKeyBoardData(String functionKey, String keyName) {
        if (keyName != null) {
            if (DEBUG_KEY_LOG) {
                Log.d(TAG, "sendKeyBoardData keyName=" + keyName);
            }
            sendKeyboardRequest(functionKey, keyName);
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    MainActivity.mKeyboardRequestSent = true;
                }
            }, 10);
        }
    }

    /**
     * Send keyboard press event (key down) - without automatic release
     * @param functionKey modifier keys
     * @param keyName key to press
     */
    public static void sendKeyBoardPress(String functionKey, String keyName) {
        if (keyName == null) {
            Log.w(TAG, "sendKeyBoardPress: keyName is null");
            return;
        }

        if (DEBUG_KEY_LOG) {
            Log.d(TAG, "Key press: functionKey='" + functionKey + "' keyName='" + keyName
                    + "' thread=" + Thread.currentThread().getName());
        }
        
        new Thread(() -> {
            try {
                if (usbDeviceManager == null || !usbDeviceManager.isConnected()) {
                    Log.e(TAG, "sendKeyBoardPress: USB device not connected");
                    return;
                }

                String sendKBData = CH9329MSKBMap.getKeyCodeMap().get("prefix1") +
                        CH9329MSKBMap.getKeyCodeMap().get("prefix2") +
                        CH9329MSKBMap.getKeyCodeMap().get("address") +
                        CH9329MSKBMap.CmdData().get("CmdKB_HID") +
                        CH9329MSKBMap.DataLen().get("DataLenKB") +
                        functionKey +
                        CH9329MSKBMap.DataNull().get("DataNull") +
                        currentKeyCodeMap.get(keyName) +
                        CH9329MSKBMap.DataNull().get("DataNull") +
                        CH9329MSKBMap.DataNull().get("DataNull") +
                        CH9329MSKBMap.DataNull().get("DataNull") +
                        CH9329MSKBMap.DataNull().get("DataNull") +
                        CH9329MSKBMap.DataNull().get("DataNull");

                sendKBData = sendKBData + CH9329Function.makeChecksum(sendKBData);

                if (DEBUG_KEY_LOG) {
                    Log.d(TAG, "Key press frame: " + sendKBData);
                }
                CH9329Function.checkSendLogData(sendKBData);

                byte[] sendKBDataBytes = CH9329Function.hexStringToByteArray(sendKBData);

                try {
                    boolean result = usbDeviceManager.writeData(sendKBDataBytes);
                    if (!result) {
                        Log.e(TAG, "Key press write returned false");
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Error writing key press: " + e.getMessage(), e);
                }

            } catch (Exception e) {
                Log.e(TAG, "Exception in sendKeyBoardPress: " + e.getMessage(), e);
            }
        }).start();
    }

    // Static executor for sequential keyboard operations - ensures press completes before release
    private static final java.util.concurrent.ExecutorService keyboardExecutor =
        java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "Keyboard-Executor");
            t.setDaemon(true);
            return t;
        });

    // Track currently pressed keys to avoid duplicate presses from browser duplicate events
    private static final java.util.Set<String> currentlyPressedKeys = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Send a complete key press and release sequence for simple key events.
     * Used by WebRTC sendKeyboardKey() for single key events where browser sends
     * both keydown and keyup - this handles the full cycle atomically.
     */
    public static void sendKeyBoardPressAndRelease(String functionKey, String keyName) {
        if (keyName == null) {
            Log.w(TAG, "sendKeyBoardPressAndRelease: keyName is null");
            return;
        }

        // Skip if key is already pressed (prevents duplicate from browser double-firing)
        if (!currentlyPressedKeys.add(keyName)) {
            return;
        }

        keyboardExecutor.execute(() -> {
            try {
                if (!sendKeyBoardPressSync(functionKey, keyName)) {
                    Log.e(TAG, "sendKeyBoardPressAndRelease: press failed, aborting release");
                    currentlyPressedKeys.remove(keyName);
                    return;
                }

                // Give the target time to register the press before releasing it.
                Thread.sleep(50);

                sendKeyBoardReleaseSync();
                currentlyPressedKeys.remove(keyName);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                currentlyPressedKeys.remove(keyName);
            } catch (Exception e) {
                Log.e(TAG, "sendKeyBoardPressAndRelease failed: " + e.getMessage(), e);
                currentlyPressedKeys.remove(keyName);
            }
        });
    }

    /**
     * Queue a key press on the executor thread.
     * Used by WebRTC when browser sends keydown separately from keyup.
     */
    public static void sendKeyBoardPressQueued(String functionKey, String keyName) {
        if (keyName == null) {
            Log.w(TAG, "sendKeyBoardPressQueued: keyName is null");
            return;
        }

        // Skip if key is already pressed (prevents duplicate from browser double-firing)
        if (!currentlyPressedKeys.add(keyName)) {
            return;
        }

        keyboardExecutor.execute(() -> {
            try {
                sendKeyBoardPressSync(functionKey, keyName);
            } catch (Exception e) {
                Log.e(TAG, "sendKeyBoardPressQueued failed: " + e.getMessage(), e);
                currentlyPressedKeys.remove(keyName);
            }
        });
    }

    /**
     * Queue a key release on the executor thread.
     * Used by WebRTC when browser sends keyup separately from keydown.
     * This ensures release always happens AFTER all queued press operations.
     */
    public static void sendKeyBoardReleaseQueued() {
        keyboardExecutor.execute(() -> {
            try {
                sendKeyBoardReleaseSync();
                currentlyPressedKeys.clear();
            } catch (Exception e) {
                Log.e(TAG, "sendKeyBoardReleaseQueued failed: " + e.getMessage(), e);
            }
        });
    }

    /**
     * Synchronous key press - must be called from executor thread
     */
    private static boolean sendKeyBoardPressSync(String functionKey, String keyName) {
        try {
            if (usbDeviceManager == null || !usbDeviceManager.isConnected()) {
                Log.e(TAG, "❌ sendKeyBoardPressSync: USB device not connected");
                return false;
            }

            String sendKBData = CH9329MSKBMap.getKeyCodeMap().get("prefix1") +
                    CH9329MSKBMap.getKeyCodeMap().get("prefix2") +
                    CH9329MSKBMap.getKeyCodeMap().get("address") +
                    CH9329MSKBMap.CmdData().get("CmdKB_HID") +
                    CH9329MSKBMap.DataLen().get("DataLenKB") +
                    functionKey +
                    CH9329MSKBMap.DataNull().get("DataNull") +
                    currentKeyCodeMap.get(keyName) +
                    CH9329MSKBMap.DataNull().get("DataNull") +
                    CH9329MSKBMap.DataNull().get("DataNull") +
                    CH9329MSKBMap.DataNull().get("DataNull") +
                    CH9329MSKBMap.DataNull().get("DataNull") +
                    CH9329MSKBMap.DataNull().get("DataNull");

            sendKBData = sendKBData + CH9329Function.makeChecksum(sendKBData);

            if (DEBUG_KEY_LOG) {
                Log.d(TAG, "Sync press command: " + sendKBData);
            }

            byte[] sendKBDataBytes = CH9329Function.hexStringToByteArray(sendKBData);

            long writeStart = System.currentTimeMillis();
            boolean result = usbDeviceManager.writeData(sendKBDataBytes);
            long writeEnd = System.currentTimeMillis();
            if (!result) {
                Log.e(TAG, "Sync press write returned false");
            } else if (DEBUG_KEY_LOG) {
                Log.d(TAG, "Sync press sent in " + (writeEnd - writeStart) + "ms");
            }
            return result;

        } catch (Exception e) {
            Log.e(TAG, "❌ Exception in sendKeyBoardPressSync: " + e.getMessage(), e);
            return false;
        }
    }

    /**
     * Synchronous key release - must be called from executor thread
     */
    private static void sendKeyBoardReleaseSync() {
        try {
            String releaseKBData = CH9329MSKBMap.getKeyCodeMap().get("release");
            if (releaseKBData == null) {
                Log.e(TAG, "❌ sendKeyBoardReleaseSync: releaseKBData is null");
                return;
            }

            if (DEBUG_KEY_LOG) {
                Log.d(TAG, "Sync release command: " + releaseKBData);
            }

            byte[] releaseKBDataBytes = CH9329Function.hexStringToByteArray(releaseKBData);

            // Use usbDeviceManager for proper device routing (serial/FE0C)
            if (usbDeviceManager != null && usbDeviceManager.isConnected()) {
                long writeStart = System.currentTimeMillis();
                boolean result = usbDeviceManager.writeData(releaseKBDataBytes);
                long writeEnd = System.currentTimeMillis();
                if (!result) {
                    Log.e(TAG, "Sync release write returned false");
                } else if (DEBUG_KEY_LOG) {
                    Log.d(TAG, "Sync release sent in " + (writeEnd - writeStart) + "ms");
                }
            } else {
                Log.e(TAG, "❌ sendKeyBoardReleaseSync: USB device not connected");
            }
        } catch (Exception e) {
            Log.e(TAG, "❌ Exception in sendKeyBoardReleaseSync: " + e.getMessage(), e);
        }
    }

    /**
     * Send keyboard release event (key up) - releases all keys
     */
    public static void sendKeyBoardRelease() {
        if (DEBUG_KEY_LOG) {
            Log.d(TAG, "Key release start, thread=" + Thread.currentThread().getName());
        }

        new Thread(() -> {
            // Small delay to ensure press was sent before release
            // This prevents release from overtaking press in the serial queue
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (DEBUG_KEY_LOG) {
                    Log.d(TAG, "Release delay interrupted: " + e.getMessage());
                }
            }

            EmptyKeyboard();
        }).start();
    }

    /**
     * Send modifier key press (Ctrl, Alt, Shift, Win) — uses modifier byte, not key byte.
     * @param modifierKey one of "Ctrl", "Shift", "Alt", "Win" (from KBShortCutKey mapping)
     */
    public static void sendModifierPress(String modifierKey) {
        if (modifierKey == null) {
            Log.w(TAG, "sendModifierPress: modifierKey is null");
            return;
        }

        if (DEBUG_KEY_LOG) {
            Log.d(TAG, "Modifier press: " + modifierKey);
        }

        new Thread(() -> {
            try {
                // Use usbDeviceManager.writeData() like other keyboard methods
                if (usbDeviceManager == null || !usbDeviceManager.isConnected()) {
                    Log.e(TAG, "sendModifierPress USB device not connected");
                    return;
                }

                String modifierValue = CH9329MSKBMap.KBShortCutKey().get(modifierKey);
                if (modifierValue == null) {
                    Log.e(TAG, "sendModifierPress: unknown modifier " + modifierKey);
                    return;
                }

                String sendKBData = CH9329MSKBMap.getKeyCodeMap().get("prefix1") +
                        CH9329MSKBMap.getKeyCodeMap().get("prefix2") +
                        CH9329MSKBMap.getKeyCodeMap().get("address") +
                        CH9329MSKBMap.CmdData().get("CmdKB_HID") +
                        CH9329MSKBMap.DataLen().get("DataLenKB") +
                        modifierValue +
                        CH9329MSKBMap.DataNull().get("DataNull") +
                        CH9329MSKBMap.DataNull().get("DataNull") +
                        CH9329MSKBMap.DataNull().get("DataNull") +
                        CH9329MSKBMap.DataNull().get("DataNull") +
                        CH9329MSKBMap.DataNull().get("DataNull") +
                        CH9329MSKBMap.DataNull().get("DataNull") +
                        CH9329MSKBMap.DataNull().get("DataNull");

                sendKBData = sendKBData + CH9329Function.makeChecksum(sendKBData);
                if (DEBUG_KEY_LOG) {
                    Log.d(TAG, "Modifier press command: " + sendKBData);
                }
                CH9329Function.checkSendLogData(sendKBData);

                byte[] sendKBDataBytes = CH9329Function.hexStringToByteArray(sendKBData);
                boolean result = usbDeviceManager.writeData(sendKBDataBytes);
                if (!result) {
                    Log.e(TAG, "Modifier press write returned false");
                }
            } catch (Exception e) {
                Log.e(TAG, "Error sending modifier press: " + e.getMessage(), e);
            }
        }).start();
    }

    /**
     * Send a keyboard report carrying only the modifier bitmask (0x01 Ctrl, 0x02 Shift,
     * 0x04 Alt, 0x08 Win) with no key codes. Used by remote clients (VNC) that track
     * modifier state themselves and need key releases that preserve held modifiers.
     */
    public static synchronized void sendModifierState(int modifierMask) {
        try {
            if (usbDeviceManager == null || !usbDeviceManager.isConnected()) {
                Log.e(TAG, "sendModifierState USB device not connected");
                return;
            }
            String sendKBData = CH9329MSKBMap.getKeyCodeMap().get("prefix1") +
                    CH9329MSKBMap.getKeyCodeMap().get("prefix2") +
                    CH9329MSKBMap.getKeyCodeMap().get("address") +
                    CH9329MSKBMap.CmdData().get("CmdKB_HID") +
                    CH9329MSKBMap.DataLen().get("DataLenKB") +
                    String.format("%02X", modifierMask & 0x0F) +
                    CH9329MSKBMap.DataNull().get("DataNull") +
                    CH9329MSKBMap.DataNull().get("DataNull") +
                    CH9329MSKBMap.DataNull().get("DataNull") +
                    CH9329MSKBMap.DataNull().get("DataNull") +
                    CH9329MSKBMap.DataNull().get("DataNull") +
                    CH9329MSKBMap.DataNull().get("DataNull") +
                    CH9329MSKBMap.DataNull().get("DataNull");

            sendKBData = sendKBData + CH9329Function.makeChecksum(sendKBData);
            CH9329Function.checkSendLogData(sendKBData);
            byte[] sendKBDataBytes = CH9329Function.hexStringToByteArray(sendKBData);
            if (!usbDeviceManager.writeData(sendKBDataBytes)) {
                Log.e(TAG, "sendModifierState write returned false");
            }
        } catch (Exception e) {
            Log.e(TAG, "Error sending modifier state: " + e.getMessage(), e);
        }
    }

    /**
     * Build a complete CH9329 keyboard report frame for an arbitrary modifier bitmask
     * and up to 6 simultaneously pressed keys (USB HID boot report).
     * Modifier byte bits: 0x01 LCtrl, 0x02 LShift, 0x04 LAlt, 0x08 LGUI,
     * 0x10 RCtrl, 0x20 RShift, 0x40 RAlt, 0x80 RGUI.
     */
    private static String buildKeyBoardReportFrame(int modifierMask, String[] keyNames) {
        String dataNull = CH9329MSKBMap.DataNull().get("DataNull");
        StringBuilder frame = new StringBuilder();
        frame.append(CH9329MSKBMap.getKeyCodeMap().get("prefix1"))
             .append(CH9329MSKBMap.getKeyCodeMap().get("prefix2"))
             .append(CH9329MSKBMap.getKeyCodeMap().get("address"))
             .append(CH9329MSKBMap.CmdData().get("CmdKB_HID"))
             .append(CH9329MSKBMap.DataLen().get("DataLenKB"))
             .append(String.format("%02X", modifierMask & 0xFF))
             .append(dataNull);

        List<String> usedCodes = new ArrayList<>();
        int slots = 0;
        if (keyNames != null) {
            for (String name : keyNames) {
                if (slots >= 6) break;
                if (name == null || name.isEmpty()) continue;
                String code = currentKeyCodeMap.get(name);
                if (code == null) {
                    Log.w(TAG, "sendKeyBoardReport: unknown key '" + name + "'");
                    continue;
                }
                // Hosts ignore reports that contain duplicate keycodes.
                if (usedCodes.contains(code)) continue;
                usedCodes.add(code);
                frame.append(code);
                slots++;
            }
        }
        while (slots < 6) {
            frame.append(dataNull);
            slots++;
        }
        String body = frame.toString();
        return body + CH9329Function.makeChecksum(body);
    }

    /**
     * Send one keyboard report carrying the given modifier bitmask and held keys.
     * Unlike sendKeyBoardFunctionPress this supports multiple simultaneous keys and
     * right-hand modifiers, and runs on the ordered keyboard executor so successive
     * reports (press / release / chord updates) reach the device in order.
     */
    public static void sendKeyBoardReport(final int modifierMask, final String[] keyNames) {
        Log.d(TAG, String.format("KB report: mask=0x%02X keys=%s",
                modifierMask & 0xFF, java.util.Arrays.toString(keyNames != null ? keyNames : new String[0])));
        keyboardExecutor.execute(() -> {
            try {
                if (usbDeviceManager == null || !usbDeviceManager.isConnected()) {
                    Log.w(TAG, "sendKeyBoardReport: USB device not connected");
                    return;
                }
                String frame = buildKeyBoardReportFrame(modifierMask, keyNames);
                CH9329Function.checkSendLogData(frame);
                byte[] bytes = CH9329Function.hexStringToByteArray(frame);
                if (!usbDeviceManager.writeData(bytes)) {
                    Log.e(TAG, "sendKeyBoardReport write returned false");
                }
            } catch (Exception e) {
                Log.e(TAG, "sendKeyBoardReport failed: " + e.getMessage(), e);
            }
        });
    }

    /**
     * Send modifier key release — sends release command to clear all modifiers.
     */
    public static void sendModifierRelease() {
        sendKeyBoardRelease();
    }

    public static void sendKeyBoardShortCut(String modifier, String key) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (usbDeviceManager == null || !usbDeviceManager.isConnected()) {
                        Log.e(TAG, "sendKeyBoardShortCut USB device not connected");
                        return;
                    }

                    //Press ShortCut
                    String sendKBData = "";
                    sendKBData =
                            CH9329MSKBMap.getKeyCodeMap().get("prefix1") +
                                    CH9329MSKBMap.getKeyCodeMap().get("prefix2") +
                                    CH9329MSKBMap.getKeyCodeMap().get("address") +
                                    CH9329MSKBMap.CmdData().get("CmdKB_HID") +
                                    CH9329MSKBMap.DataLen().get("DataLenKB") +
                                    CH9329MSKBMap.KBShortCutKey().get(modifier) +
                                    CH9329MSKBMap.DataNull().get("DataNull") +
                                    CH9329MSKBMap.getKeyCodeMap().get(key) +
                                    CH9329MSKBMap.DataNull().get("DataNull") +
                                    CH9329MSKBMap.DataNull().get("DataNull") +
                                    CH9329MSKBMap.DataNull().get("DataNull") +
                                    CH9329MSKBMap.DataNull().get("DataNull") +
                                    CH9329MSKBMap.DataNull().get("DataNull");

                    sendKBData = sendKBData + CH9329Function.makeChecksum(sendKBData);

                    CH9329Function.checkSendLogData(sendKBData);

                    byte[] sendKBDataBytes = CH9329Function.hexStringToByteArray(sendKBData);

                    try {
                        boolean result = usbDeviceManager.writeData(sendKBDataBytes);
                        if (!result) {
                            Log.e(TAG, "Failed to write shortcut key data");
                        }
                        EmptyKeyboard();
                    } catch (Exception e) {
                        Log.e(TAG, "Error writing shortcut key: " + e.getMessage());
                    }

                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }).start();
    }

    public static void sendKeyBoardFunctionCtrlAltDel() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (usbDeviceManager == null || !usbDeviceManager.isConnected()){
                        Log.e(TAG, "sendKeyBoardFunction USB device not connected");
                        return;
                    }

                    //Press Ctrl+Alt+Del
                    String sendKBData = "";
                    sendKBData =
                            CH9329MSKBMap.getKeyCodeMap().get("prefix1") +
                            CH9329MSKBMap.getKeyCodeMap().get("prefix2") +
                            CH9329MSKBMap.getKeyCodeMap().get("address") +
                            CH9329MSKBMap.CmdData().get("CmdKB_HID") +
                            CH9329MSKBMap.DataLen().get("DataLenKB") +
                            CH9329MSKBMap.KBFunctionKey().get("FunctionKey") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            "E0" + "E2" + "4C"+
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull");

                    sendKBData = sendKBData + CH9329Function.makeChecksum(sendKBData);

                    CH9329Function.checkSendLogData(sendKBData);

                    byte[] sendKBDataBytes = CH9329Function.hexStringToByteArray(sendKBData);

                    try {
                        boolean result = usbDeviceManager.writeData(sendKBDataBytes);
                        if (result) {
                            EmptyKeyboard();
                        } else {
                            Log.e(TAG, "Failed to write Ctrl+Alt+Del keyboard data");
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error writing to port: " + e.getMessage());
                    }

                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }).start();
    }

    public static void sendKeyBoardFunction(String FunctionKeyCtrlPress, String FunctionKeyShiftPress, String FunctionKeyAltPress, String FunctionKeyWinPress, String keyName) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (usbDeviceManager == null || !usbDeviceManager.isConnected()){
                        Log.e(TAG, "sendKeyBoardFunction USB device not connected");
                        return;
                    }

                    // Gets the control key mapping value
                    String ctrlValue = CH9329MSKBMap.KBShortCutKey().get(FunctionKeyCtrlPress);
                    String shiftValue = CH9329MSKBMap.KBShortCutKey().get(FunctionKeyShiftPress);
                    String altValue = CH9329MSKBMap.KBShortCutKey().get(FunctionKeyAltPress);
                    String winValue = CH9329MSKBMap.KBShortCutKey().get(FunctionKeyWinPress);

                    // Resolve to integers
                    int ctrl = ctrlValue != null ? Integer.parseInt(ctrlValue.replace("0x", ""), 16) : 0;
                    int shift = shiftValue != null ? Integer.parseInt(shiftValue.replace("0x", ""), 16) : 0;
                    int alt = altValue != null ? Integer.parseInt(altValue.replace("0x", ""), 16) : 0;
                    int win = winValue != null ? Integer.parseInt(winValue.replace("0x", ""), 16) : 0;

                    // Direct accumulation
                    int combinedValue = ctrl + shift + alt + win;

                    // Convert to a two-digit hexadecimal string
                    String combinationFunctionKey = String.format("%02X", combinedValue);

                    String sendKBData = "";
                    sendKBData = CH9329MSKBMap.getKeyCodeMap().get("prefix1") +
                            CH9329MSKBMap.getKeyCodeMap().get("prefix2") +
                            CH9329MSKBMap.getKeyCodeMap().get("address") +
                            CH9329MSKBMap.CmdData().get("CmdKB_HID") +
                            CH9329MSKBMap.DataLen().get("DataLenKB") +
                            combinationFunctionKey +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            currentKeyCodeMap.get(keyName) +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull");
                    sendKBData = sendKBData + CH9329Function.makeChecksum(sendKBData);

                    CH9329Function.checkSendLogData(sendKBData);

                    byte[] sendKBDataBytes = CH9329Function.hexStringToByteArray(sendKBData);

                    try {
                        boolean result = usbDeviceManager.writeData(sendKBDataBytes);
                        if (result) {
                            EmptyKeyboard();
                        } else {
                            Log.e(TAG, "Failed to write keyboard function data");
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error writing to port: " + e.getMessage());
                    }

                } catch (Exception e) {
                    Log.e(TAG, "sendKeyBoardFunction failed: " + e.getMessage(), e);
                }
            }
        }).start();
    }

    /**
     * Send keyboard function key press (without automatic release)
     * @param FunctionKeyCtrlPress Ctrl key state
     * @param FunctionKeyShiftPress Shift key state
     * @param FunctionKeyAltPress Alt key state
     * @param FunctionKeyWinPress Win key state
     * @param keyName the key to press
     */
    public static void sendKeyBoardFunctionPress(String FunctionKeyCtrlPress, String FunctionKeyShiftPress, String FunctionKeyAltPress, String FunctionKeyWinPress, String keyName) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (usbDeviceManager == null || !usbDeviceManager.isConnected()) {
                        Log.e(TAG, "sendKeyBoardFunctionPress USB device not connected");
                        return;
                    }

                    // Gets the control key mapping value
                    String ctrlValue = CH9329MSKBMap.KBShortCutKey().get(FunctionKeyCtrlPress);
                    String shiftValue = CH9329MSKBMap.KBShortCutKey().get(FunctionKeyShiftPress);
                    String altValue = CH9329MSKBMap.KBShortCutKey().get(FunctionKeyAltPress);
                    String winValue = CH9329MSKBMap.KBShortCutKey().get(FunctionKeyWinPress);

                    // Resolve to integers
                    int ctrl = ctrlValue != null ? Integer.parseInt(ctrlValue.replace("0x", ""), 16) : 0;
                    int shift = shiftValue != null ? Integer.parseInt(shiftValue.replace("0x", ""), 16) : 0;
                    int alt = altValue != null ? Integer.parseInt(altValue.replace("0x", ""), 16) : 0;
                    int win = winValue != null ? Integer.parseInt(winValue.replace("0x", ""), 16) : 0;

                    // Direct accumulation
                    int combinedValue = ctrl + shift + alt + win;

                    // Convert to a two-digit hexadecimal string
                    String combinationFunctionKey = String.format("%02X", combinedValue);

                    String sendKBData = "";
                    sendKBData = CH9329MSKBMap.getKeyCodeMap().get("prefix1") +
                            CH9329MSKBMap.getKeyCodeMap().get("prefix2") +
                            CH9329MSKBMap.getKeyCodeMap().get("address") +
                            CH9329MSKBMap.CmdData().get("CmdKB_HID") +
                            CH9329MSKBMap.DataLen().get("DataLenKB") +
                            combinationFunctionKey +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            currentKeyCodeMap.get(keyName) +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull");
                    
                    if (DEBUG_KEY_LOG) {
                        Log.d(TAG, "=== KEY PRESS === FunctionKey: " + combinationFunctionKey + ", keyName: " + keyName);
                    }
                    
                    sendKBData = sendKBData + CH9329Function.makeChecksum(sendKBData);

                    CH9329Function.checkSendLogData(sendKBData);

                    byte[] sendKBDataBytes = CH9329Function.hexStringToByteArray(sendKBData);

                    try {
                        boolean result = usbDeviceManager.writeData(sendKBDataBytes);
                        if (!result) {
                            Log.e(TAG, "Failed to write keyboard function press data");
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error writing to port: " + e.getMessage());
                    }

                } catch (Exception e) {
                    Log.e(TAG, "Exception in sendKeyBoardFunctionPress: " + e.getMessage(), e);
                }
            }
        }).start();
    }

    public static void sendKeyboardRequest(String function_key, String keyName) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (usbDeviceManager == null || !usbDeviceManager.isConnected()) {
                        Log.e(TAG, "sendKeyboardRequest USB device not connected");
                        return;
                    }

                    String sendKBData = "";
                    sendKBData = CH9329MSKBMap.getKeyCodeMap().get("prefix1") +
                            CH9329MSKBMap.getKeyCodeMap().get("prefix2") +
                            CH9329MSKBMap.getKeyCodeMap().get("address") +
                            CH9329MSKBMap.CmdData().get("CmdKB_HID") +
                            CH9329MSKBMap.DataLen().get("DataLenKB") +
                            function_key +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            currentKeyCodeMap.get(keyName) +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull");

                    sendKBData = sendKBData + CH9329Function.makeChecksum(sendKBData);

                    CH9329Function.checkSendLogData(sendKBData);

                    byte[] sendKBDataBytes = CH9329Function.hexStringToByteArray(sendKBData);

                    try {
                        boolean result = usbDeviceManager.writeData(sendKBDataBytes);
                        if (!result) {
                            Log.e(TAG, "Key press write returned false");
                        }

                        // Add small delay before releasing key to ensure proper key press registration
                        try {
                            Thread.sleep(10);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                        }

                        // Release the key immediately after
                        KeyBoardManager.EmptyKeyboard();
                    } catch (Exception e) {
                        Log.e(TAG, "Error writing key data: " + e.getMessage());
                    }

                } catch (Exception e) {
                    Log.e(TAG, "sendKeyboardRequest failed: " + e.getMessage(), e);
                }
            }
        }).start();
    }

    public static void sendKeyboardMultiple(String keyName) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (usbDeviceManager == null || !usbDeviceManager.isConnected()) {
                        Log.e(TAG, "sendKeyboardMultiple USB device not connected");
                        return;
                    }

                    String sendKBData = "";
                    sendKBData = CH9329MSKBMap.getKeyCodeMap().get("prefix1") +
                            CH9329MSKBMap.getKeyCodeMap().get("prefix2") +
                            CH9329MSKBMap.getKeyCodeMap().get("address") +
                            CH9329MSKBMap.CmdData().get("CmdKB_HID") +
                            CH9329MSKBMap.DataLen().get("DataLenKB") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.getKeyCodeMap().get(keyName) +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull") +
                            CH9329MSKBMap.DataNull().get("DataNull");

                    sendKBData = sendKBData + CH9329Function.makeChecksum(sendKBData);

                    CH9329Function.checkSendLogData(sendKBData);

                    byte[] sendKBDataBytes = CH9329Function.hexStringToByteArray(sendKBData);

                    try {
                        boolean result = usbDeviceManager.writeData(sendKBDataBytes);
                        if (!result) {
                            Log.e(TAG, "Failed to write keyboard multiple data");
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error writing to port: " + e.getMessage());
                    }

                    KeyBoardManager.EmptyKeyboard();

                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }).start();
    }

    public KeyBoardManager(Context context) {
        this.context = context;
    }

    //release all keyboard button
    public static void EmptyKeyboard() {
        // Called on every key release, so only real failures are logged.
        if (usbDeviceManager != null && usbDeviceManager.isConnected()) {
            String releaseKBData = CH9329MSKBMap.getKeyCodeMap().get("release");
            if (releaseKBData == null) {
                Log.e(TAG, "EmptyKeyboard: release command missing");
                return;
            }

            CH9329Function.ReleaseSendLogData(releaseKBData);

            byte[] releaseKBDataBytes = CH9329Function.hexStringToByteArray(releaseKBData);
            if (releaseKBDataBytes == null || releaseKBDataBytes.length == 0) {
                Log.e(TAG, "EmptyKeyboard: release bytes empty");
                return;
            }

            try {
                if (!usbDeviceManager.writeData(releaseKBDataBytes)) {
                    Log.e(TAG, "EmptyKeyboard: writeData returned false");
                }
            } catch (Exception e) {
                Log.e(TAG, "EmptyKeyboard: " + e.getMessage(), e);
            }
            return;
        }

        // No fallback to direct port access — UsbDeviceManager.port is a static reference
        // that may not reflect the actual connection state, and port.write() uses
        // testConnection() which fails on some CH340 chips.
        Log.e(TAG, "EmptyKeyboard: device not connected, cannot send key release");
    }
}
