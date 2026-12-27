package com.openterface.AOS.rustdesk;

/**
 * Translates RustDesk MouseEvent / KeyEvent protobuf messages into CH9329 HID actions.
 * No Android dependencies so the mapping can be unit-tested on the JVM.
 */
public final class RdInputRouter {
    public interface Sink {
        void mouseMove(float hidX, float hidY);
        void mouseDown(String clickType, float hidX, float hidY);
        void mouseUp(float hidX, float hidY);
        void mouseScroll(float hidX, float hidY, int deltaY);
        void keyboardPress(String functionKey, String keyName);
        void keyboardRelease();
    }

    private final Sink sink;
    private int frameWidth = 1920;
    private int frameHeight = 1080;
    private float cursorX = 2048f;
    private float cursorY = 2048f;
    private int modifierBits = 0;

    public RdInputRouter(Sink sink) {
        this.sink = sink;
    }

    public void setFramebufferSize(int width, int height) {
        if (width > 0 && height > 0) {
            this.frameWidth = width;
            this.frameHeight = height;
        }
    }

    public void reset() {
        modifierBits = 0;
        cursorX = 2048f;
        cursorY = 2048f;
    }

    private float[] toHid(int x, int y) {
        float hx = Math.max(0f, Math.min(4095f, x / (float) frameWidth * 4095f));
        float hy = Math.max(0f, Math.min(4095f, y / (float) frameHeight * 4095f));
        return new float[]{hx, hy};
    }

    // ------------------------------ Mouse ------------------------------

    public void onMouseEvent(RdMessages.Incoming msg) {
        int type = msg.mouseMask & RdMessages.MOUSE_TYPE_MASK;
        int buttons = (msg.mouseMask >> 3) & 0xFF;
        float[] hid = toHid(msg.mouseX, msg.mouseY);
        cursorX = hid[0];
        cursorY = hid[1];

        switch (type) {
            case RdMessages.MOUSE_TYPE_MOVE:
                sink.mouseMove(hid[0], hid[1]);
                break;
            case RdMessages.MOUSE_TYPE_DOWN: {
                String click = clickType(buttons);
                sink.mouseDown(click, hid[0], hid[1]);
                break;
            }
            case RdMessages.MOUSE_TYPE_UP:
                sink.mouseUp(hid[0], hid[1]);
                break;
            case RdMessages.MOUSE_TYPE_WHEEL:
            case RdMessages.MOUSE_TYPE_TRACKPAD: {
                // RustDesk client sends positive y for wheel-down; HID wheel delta
                // is inverted to match OS scroll direction.
                int steps = -(msg.mouseY / 40);
                if (steps == 0 && msg.mouseY != 0) steps = msg.mouseY > 0 ? -1 : 1;
                steps = Math.max(-3, Math.min(3, steps));
                sink.mouseScroll(cursorX, cursorY, steps);
                break;
            }
            case RdMessages.MOUSE_TYPE_MOVE_RELATIVE: {
                cursorX = Math.max(0f, Math.min(4095f, cursorX + msg.mouseX));
                cursorY = Math.max(0f, Math.min(4095f, cursorY + msg.mouseY));
                sink.mouseMove(cursorX, cursorY);
                break;
            }
            default:
                break;
        }
    }

    private static String clickType(int buttons) {
        if ((buttons & RdMessages.BUTTON_LEFT) != 0) return "SecLeftData";
        if ((buttons & RdMessages.BUTTON_RIGHT) != 0) return "SecRightData";
        if ((buttons & RdMessages.BUTTON_WHEEL) != 0) return "SecMiddleData";
        if ((buttons & RdMessages.BUTTON_BACK) != 0) return "SecBackData";
        if ((buttons & RdMessages.BUTTON_FORWARD) != 0) return "SecForwardData";
        return "SecNullData";
    }

    // ----------------------------- Keyboard -----------------------------

    public void onKeyEvent(RdMessages.Incoming msg) {
        int mods = modifierBitsFromRd(msg.modifiers);
        String functionKey;

        if (msg.keyUnionType == RdMessages.KEY_CONTROL) {
            int ck = (int) msg.keyValue;
            String name = controlKeyToKeyName(ck);
            if (name == null) return;
            // Track our own modifier state for Map-mode clients that do not attach
            // modifiers to every subsequent key event.
            int modBit = controlKeyToModBit(ck);
            if (modBit != 0) {
                if (msg.keyDown) modifierBits |= modBit;
                else modifierBits &= ~modBit;
            }
            functionKey = modBit != 0 ? "00" : String.format("%02x", modifierBits);
            if (msg.keyDown) sink.keyboardPress(functionKey, name);
            else sink.keyboardRelease();
            return;
        }

        String keyName = null;
        if (msg.keyUnionType == RdMessages.KEY_CHR) {
            // Windows peer platform => client sends Windows set-1 scancodes;
            // extended keys arrive as (0xE0 << 8) | scancode.
            keyName = scancodeToKeyName((int) msg.keyValue);
        } else if (msg.keyUnionType == RdMessages.KEY_UNICODE && msg.keyValue >= 0x20 && msg.keyValue <= 0x7E) {
            keyName = String.valueOf((char) msg.keyValue);
        }
        if (keyName == null) return;

        functionKey = String.format("%02x", modifierBits | mods);
        // A standalone shift press/release in Map mode may arrive as chr=0x2A/0x36;
        // scancodeToKeyName returns the modifier key name so the CH9329 modifier
        // line is driven directly.
        if (msg.keyDown) sink.keyboardPress(functionKey, keyName);
        else sink.keyboardRelease();
    }

    private static int modifierBitsFromRd(java.util.List<Integer> modifiers) {
        int bits = 0;
        for (Integer ck : modifiers) {
            int b = controlKeyToModBit(ck);
            if (b != 0) bits |= b;
        }
        return bits;
    }

    /** CH9329 functionKey bits: 0x01=Ctrl, 0x02=Shift, 0x04=Alt, 0x08=Win. */
    private static int controlKeyToModBit(int ck) {
        switch (ck) {
            case RdMessages.CK_CONTROL: return 0x01;
            case RdMessages.CK_SHIFT: return 0x02;
            case RdMessages.CK_ALT: return 0x04;
            case RdMessages.CK_META: return 0x08;
            case RdMessages.CK_RCONTROL: return 0x10;
            case RdMessages.CK_RSHIFT: return 0x20;
            case RdMessages.CK_RALT: return 0x40;
            default: return 0;
        }
    }

    private static String controlKeyToKeyName(int ck) {
        switch (ck) {
            case RdMessages.CK_SHIFT: return "SHIFT_LEFT";
            case RdMessages.CK_RSHIFT: return "SHIFT_RIGHT";
            case RdMessages.CK_CONTROL: return "CTRL_LEFT";
            case RdMessages.CK_RCONTROL: return "CTRL_RIGHT";
            case RdMessages.CK_ALT: return "ALT_LEFT";
            case RdMessages.CK_RALT: return "ALT_RIGHT";
            case RdMessages.CK_META: return "Win";
            case 2: return "BACK";        // Backspace
            case 3: return "CAPS_LOCK";
            case 5: return "Delete";
            case 6: return "DPAD_DOWN";
            case 7: return "MOVE_END";
            case 8: return "Esc";
            case 9: return "F1";
            case 10: return "F10";
            case 11: return "F11";
            case 12: return "F12";
            case 13: return "F2";
            case 14: return "F3";
            case 15: return "F4";
            case 16: return "F5";
            case 17: return "F6";
            case 18: return "F7";
            case 19: return "F8";
            case 20: return "F9";
            case 21: return "Home";
            case 22: return "DPAD_LEFT";
            case 25: return "PAGE_DOWN";
            case 26: return "PAGE_UP";
            case 27: return "ENTER";
            case 28: return "DPAD_RIGHT";
            case 30: return "SPACE";
            case 31: return "TAB";
            case 32: return "DPAD_UP";
            default: return null;
        }
    }

    private static final String[] SCANCODES = new String[256];
    static {
        String[] base = {
            null, "Esc", "1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "MINUS", "EQUALS", "BACK", "TAB",
            "q", "w", "e", "r", "t", "y", "u", "i", "o", "p", "LEFT_BRACKET", "RIGHT_BRACKET", "ENTER", "CTRL_LEFT",
            "a", "s", "d", "f", "g", "h", "j", "k", "l", "SEMICOLON", "APOSTROPHE", "GRAVE", "SHIFT_LEFT", "BACKSLASH",
            "z", "x", "c", "v", "b", "n", "m", "COMMA", "PERIOD", "SLASH", "SHIFT_RIGHT",
            "NUMPAD_MULTIPLY", "ALT_LEFT", "SPACE", "CAPS_LOCK",
            "F1", "F2", "F3", "F4", "F5", "F6", "F7", "F8", "F9", "F10", "NUM_LOCK", "SCROLL_LOCK",
            "NUMPAD_7", "NUMPAD_8", "NUMPAD_9", "NUMPAD_SUBTRACT",
            "NUMPAD_4", "NUMPAD_5", "NUMPAD_6", "NUMPAD_ADD",
            "NUMPAD_1", "NUMPAD_2", "NUMPAD_3", "NUMPAD_0", "NUMPAD_DECIMAL",
            null, null, null, "F11", "F12"
        };
        for (int i = 1; i < base.length; i++) SCANCODES[i] = base[i];
    }

    private static String scancodeToKeyName(int code) {
        if (code > 0xFF) {
            int ext = code >> 8;
            int low = code & 0xFF;
            if (ext == 0xE0) {
                switch (low) {
                    case 0x1C: return "NUMPAD_ENTER";
                    case 0x1D: return "CTRL_RIGHT";
                    case 0x20: return "ALT_RIGHT";
                    case 0x35: return "NUMPAD_DIVIDE";
                    case 0x37: return "PrtSc";
                    case 0x38: return "Win";
                    case 0x47: return "Home";
                    case 0x48: return "DPAD_UP";
                    case 0x49: return "PAGE_UP";
                    case 0x4B: return "DPAD_LEFT";
                    case 0x4D: return "DPAD_RIGHT";
                    case 0x4F: return "MOVE_END";
                    case 0x50: return "DPAD_DOWN";
                    case 0x51: return "PAGE_DOWN";
                    case 0x52: return "Ins";
                    case 0x53: return "Delete";
                    default: return null;
                }
            }
            return null;
        }
        return code >= 0 && code < SCANCODES.length ? SCANCODES[code] : null;
    }
}
