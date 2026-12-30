package com.openterface.AOS.utils;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ClipboardTextInserterTest {

    @Test
    public void pasteIntoEmptyEditor() {
        ClipboardTextInserter.Result r = ClipboardTextInserter.insert("", 0, 0, "hello");
        assertEquals("hello", r.text);
        assertEquals(5, r.cursor);
    }

    @Test
    public void pasteAppendsAtCursor() {
        ClipboardTextInserter.Result r = ClipboardTextInserter.insert("abc", 3, 3, "def");
        assertEquals("abcdef", r.text);
        assertEquals(6, r.cursor);
    }

    @Test
    public void pasteInMiddleSplitsText() {
        ClipboardTextInserter.Result r = ClipboardTextInserter.insert("abef", 2, 2, "cd");
        assertEquals("abcdef", r.text);
        assertEquals(4, r.cursor);
    }

    @Test
    public void pasteReplacesSelection() {
        ClipboardTextInserter.Result r = ClipboardTextInserter.insert("hello world", 6, 11, "there");
        assertEquals("hello there", r.text);
        assertEquals(11, r.cursor);
    }

    @Test
    public void reversedSelectionIsNormalized() {
        ClipboardTextInserter.Result r = ClipboardTextInserter.insert("hello world", 11, 6, "there");
        assertEquals("hello there", r.text);
        assertEquals(11, r.cursor);
    }

    @Test
    public void negativeSelectionIsClampedToStart() {
        // EditText returns -1 when it has no cursor (e.g. not focused yet)
        ClipboardTextInserter.Result r = ClipboardTextInserter.insert("abc", -1, -1, "xy");
        assertEquals("xyabc", r.text);
        assertEquals(2, r.cursor);
    }

    @Test
    public void outOfRangeSelectionIsClampedToEnd() {
        ClipboardTextInserter.Result r = ClipboardTextInserter.insert("abc", 99, 99, "xy");
        assertEquals("abcxy", r.text);
        assertEquals(5, r.cursor);
    }

    @Test
    public void nullCurrentActsAsEmpty() {
        ClipboardTextInserter.Result r = ClipboardTextInserter.insert(null, 0, 0, "xy");
        assertEquals("xy", r.text);
        assertEquals(2, r.cursor);
    }

    @Test
    public void nullClipIsNoOp() {
        ClipboardTextInserter.Result r = ClipboardTextInserter.insert("abc", 1, 1, null);
        assertEquals("abc", r.text);
        assertEquals(1, r.cursor);
    }
}
