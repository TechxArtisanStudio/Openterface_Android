package com.openterface.AOS.utils;

/**
 * Pure text-editing helper for pasting clipboard content into the IME composer.
 *
 * <p>Inserts the pasted text at the current selection (replacing the selection when it
 * is non-empty) and reports where the cursor should end up. Selection indices coming
 * from an unfocused/empty EditText can be -1 or out of range, so they are clamped.
 */
public final class ClipboardTextInserter {

    private ClipboardTextInserter() {}

    /** Result of an insertion: the new editor content and the cursor offset after the pasted text. */
    public static final class Result {
        public final String text;
        public final int cursor;

        public Result(String text, int cursor) {
            this.text = text;
            this.cursor = cursor;
        }
    }

    public static Result insert(CharSequence current, int selStart, int selEnd, String clip) {
        String base = current == null ? "" : current.toString();
        String pasted = clip == null ? "" : clip;

        int start = clamp(selStart, base.length());
        int end = clamp(selEnd, base.length());
        if (start > end) {
            int tmp = start;
            start = end;
            end = tmp;
        }

        String text = base.substring(0, start) + pasted + base.substring(end);
        return new Result(text, start + pasted.length());
    }

    private static int clamp(int value, int length) {
        return Math.max(0, Math.min(value, length));
    }
}
