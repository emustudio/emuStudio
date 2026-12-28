/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.adm3a;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class DisplayTest {
    private Display display;
    private ScreenStub screen;

    @Before
    public void setUp() {
        display = new Display();
        screen = new ScreenStub(Display.COLUMNS, Display.ROWS);
        display.attach(screen);
    }

    private void write(String text) {
        for (char c : text.toCharArray()) {
            display.write((byte) c);
        }
    }

    private void assertCursor(int column, int row) {
        assertEquals(column, display.getCursorColumn());
        assertEquals(row, display.getCursorRow());
        assertEquals(column, screen.cursorColumn);
        assertEquals(row, screen.cursorRow);
    }

    @Test
    public void testCharactersArePrinted() {
        write("Hello\r\nworld");
        assertEquals("Hello", display.getLine(0));
        assertEquals("world", display.getLine(1));
        assertEquals("Hello", screen.line(0));
        assertEquals("world", screen.line(1));
        assertCursor(5, 1);
    }

    @Test
    public void testLastColumnContinuesOnNextLine() {
        write("x".repeat(Display.COLUMNS) + "y");
        assertEquals("x".repeat(Display.COLUMNS), display.getLine(0));
        assertEquals("y", display.getLine(1));
        assertCursor(1, 1);
    }

    @Test
    public void testLineFeedOnLastRowRollsScreen() {
        write("top");
        write("\n".repeat(Display.ROWS - 1) + "bottom\n");
        assertEquals("", display.getLine(0));
        assertEquals("   bottom", display.getLine(Display.ROWS - 2));
        assertEquals("   bottom", screen.line(Display.ROWS - 2));
        assertEquals("", display.getLine(Display.ROWS - 1));
        assertCursor(9, Display.ROWS - 1);
    }

    @Test
    public void testCursorMovesStopAtEdges() {
        write("\b\u000B");
        assertCursor(0, 0);
        write("\u000C\u000C\n\u000B");
        assertCursor(2, 0);
        write("ab\b");
        assertCursor(3, 0);
        display.write((byte) 0x1B);
        write("= " + (char) (32 + Display.COLUMNS - 1));
        write("\u000C");
        assertCursor(Display.COLUMNS - 1, 0);
    }

    @Test
    public void testClearScreenAndHome() {
        write("text\r\nmore");
        write("\u001E");
        assertCursor(0, 0);
        assertEquals("text", display.getLine(0));
        write("\u001A");
        assertEquals("", display.getLine(0));
        assertEquals("", screen.line(1));
        assertCursor(0, 0);
    }

    @Test
    public void testEscapeSequenceLoadsCursor() {
        write("\u001B=" + (char) (32 + 5) + (char) (32 + 10) + "*");
        assertEquals("          *", display.getLine(5));
        assertCursor(11, 5);
    }

    @Test
    public void testEscapeRowIsLimitedToScreen() {
        write("\u001B=" + (char) (32 + 30) + (char) (32 + 2));
        assertCursor(2, Display.ROWS - 1);
    }

    @Test
    public void testInvalidEscapeSequenceIsCancelled() {
        write("\u001BA");
        assertEquals("A", display.getLine(0));
        write("\u001B=\u0001B");
        assertEquals("AB", display.getLine(0));
    }

    @Test
    public void testHereIsPrintsMessage() {
        write("\u0005");
        assertEquals(Display.HERE_IS, display.getLine(0));
    }

    @Test
    public void testIgnoredCodes() {
        write("\u0007\u000E\u000F\u007F\u0000");
        assertEquals("", display.getLine(0));
        assertCursor(0, 0);
    }

    @Test
    public void testRollLineKeepsCursor() {
        write("a\r\nb");
        display.rollLine();
        assertEquals("b", display.getLine(0));
        assertEquals("b", screen.line(0));
        assertCursor(1, 1);
    }

    @Test
    public void testAttachShowsCurrentContent() {
        write("before");
        ScreenStub other = new ScreenStub(Display.COLUMNS, Display.ROWS);
        display.attach(other);
        assertEquals("before", other.line(0));
        assertEquals(6, other.cursorColumn);
    }
}
