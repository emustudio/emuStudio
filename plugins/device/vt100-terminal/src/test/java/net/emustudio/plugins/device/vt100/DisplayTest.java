/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class DisplayTest {
    private static final int COLUMNS = 10;
    private static final int ROWS = 3;
    private static final String ESC = "\u001b";

    private Display display;
    private ScreenStub screen;

    @Before
    public void setUp() {
        display = new Display(COLUMNS, ROWS);
        screen = new ScreenStub(COLUMNS, ROWS);
    }

    private void write(String text) {
        for (char c : text.toCharArray()) {
            display.write((byte) c);
        }
    }

    private void assertCursor(int column, int row) {
        assertEquals("column", column, display.getCursorColumn());
        assertEquals("row", row, display.getCursorRow());
    }

    private void assertLines(String... lines) {
        for (int row = 0; row < ROWS; row++) {
            String expected = row < lines.length ? lines[row] : "";
            assertEquals("display row " + row, expected, display.getLine(row));
            assertEquals("screen row " + row, expected, screen.line(row));
        }
    }

    @Test
    public void testPrintMovesCursor() {
        display.attach(screen);
        write("ab");
        assertLines("ab");
        assertCursor(2, 0);
        assertEquals(2, screen.cursorColumn);
        assertEquals(0, screen.cursorRow);
    }

    @Test
    public void testCursorPositionIsOneBasedAndStaysOnScreen() {
        write(ESC + "[2;3H");
        assertCursor(2, 1);
        write(ESC + "[99;99f");
        assertCursor(COLUMNS - 1, ROWS - 1);
        write(ESC + "[H");
        assertCursor(0, 0);
        write(ESC + "[3H");
        assertCursor(0, 2);
    }

    @Test
    public void testCursorMovesStopAtMargins() {
        write(ESC + "[A");
        assertCursor(0, 0);
        write(ESC + "[D");
        assertCursor(0, 0);
        write(ESC + "[20C");
        assertCursor(COLUMNS - 1, 0);
        write(ESC + "[5B");
        assertCursor(COLUMNS - 1, ROWS - 1);
        write(ESC + "[A" + ESC + "[3D");
        assertCursor(COLUMNS - 4, ROWS - 2);
    }

    @Test
    public void testBackspaceAndCarriageReturn() {
        display.attach(screen);
        write("abc\b");
        assertCursor(2, 0);
        write("\r");
        assertCursor(0, 0);
        write("\b");
        assertCursor(0, 0);
        write("x");
        assertLines("xbc");
    }

    @Test
    public void testTabMovesToNextStopWithoutWrapping() {
        write("\t");
        assertCursor(8, 0);
        write("\t");
        assertCursor(COLUMNS - 1, 0);
    }

    @Test
    public void testFullLineWrapsWithNextCharacter() {
        display.attach(screen);
        write("0123456789");
        assertCursor(COLUMNS - 1, 0);
        write("a");
        assertLines("0123456789", "a");
        assertCursor(1, 1);
    }

    @Test
    public void testNewLineAfterFullLineDoesNotSkipLine() {
        display.attach(screen);
        write("0123456789\nb");
        assertLines("0123456789", "b");
    }

    @Test
    public void testLineFeedOnLastRowScrollsUp() {
        display.attach(screen);
        write("1\n2\n3\n4");
        assertLines("2", "3", "4");
        assertCursor(1, ROWS - 1);
    }

    @Test
    public void testWrapOnLastRowScrollsUp() {
        display.attach(screen);
        write("\n\n0123456789x");
        assertLines("", "0123456789", "x");
    }

    @Test
    public void testReverseIndexOnFirstRowScrollsDown() {
        display.attach(screen);
        write("1\n2\n3" + ESC + "[H" + ESC + "M");
        assertLines("", "1", "2");
        assertCursor(0, 0);
    }

    @Test
    public void testIndexAndNextLine() {
        write("ab" + ESC + "D");
        assertCursor(2, 1);
        write(ESC + "E");
        assertCursor(0, 2);
    }

    @Test
    public void testEraseInLine() {
        display.attach(screen);
        write("0123456789" + ESC + "[1;4H" + ESC + "[K");
        assertLines("012");
        write(ESC + "[1K");
        assertLines("");
    }

    @Test
    public void testEraseInDisplay() {
        display.attach(screen);
        write("aaa\nbbb\nccc" + ESC + "[2;2H" + ESC + "[J");
        assertLines("aaa", "b");
        write(ESC + "[1J");
        assertLines("", "");
        write("x\ny" + ESC + "[2J");
        assertLines();
        assertCursor(1, 2);
    }

    @Test
    public void testEraseCharacters() {
        write("0123456789" + ESC + "[1;3H" + ESC + "[3X");
        assertEquals("01   56789", display.getLine(0));
        assertCursor(2, 0);
    }

    @Test
    public void testSaveAndRestoreCursor() {
        write("ab" + ESC + "7\n\ncd" + ESC + "8x");
        assertEquals("abx", display.getLine(0));
        assertCursor(3, 0);
    }

    @Test
    public void testUnsupportedSequencesPrintNothing() {
        write(ESC + "[1;31m" + ESC + "Pq#" + (char) 0x9C + ESC + "]0;title" + (char) 0x9C + "x");
        assertEquals("x", display.getLine(0));
    }

    @Test
    public void testSubstituteCancelsSequence() {
        write(ESC + "[2" + (char) 0x1A + "J");
        assertEquals("¿J", display.getLine(0));
    }

    @Test
    public void testAttachCopiesContentAndCursor() {
        write("hi\nyou");
        display.attach(screen);
        assertLines("hi", "you");
        assertEquals(3, screen.cursorColumn);
        assertEquals(1, screen.cursorRow);
    }

    @Test
    public void testClearCancelsUnfinishedSequence() {
        display.attach(screen);
        write("abc" + ESC + "[2");
        display.clear();
        assertLines();
        assertCursor(0, 0);
        write("J");
        assertLines("J");
    }

    @Test(expected = IllegalArgumentException.class)
    public void testSizeMustNotBeEmpty() {
        new Display(0, 1);
    }
}
