/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextAttributes.Effect;
import org.junit.Before;
import org.junit.Test;

import java.util.EnumSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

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

    private void assertColors(int foreground, int background, int column) {
        TextAttributes attributes = screen.attributes[0][column];
        assertEquals("foreground", Integer.toHexString(foreground), Integer.toHexString(attributes.getForeground()));
        assertEquals("background", Integer.toHexString(background), Integer.toHexString(attributes.getBackground()));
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
    public void testTabStopsCanBeSet() {
        write(ESC + "[1;4H" + ESC + "H" + ESC + "[1;6H" + (char) 0x88);
        assertCursor(5, 0);
        assertEquals("", display.getLine(0));
        write("\r\t");
        assertCursor(3, 0);
        write("\t");
        assertCursor(5, 0);
        write("\t");
        assertCursor(8, 0);
    }

    @Test
    public void testTabStopsCanBeCleared() {
        write(ESC + "[1;4H" + ESC + "H" + ESC + "[1;6H" + ESC + "H" + ESC + "[1;4H" + ESC + "[g\r\t");
        assertCursor(5, 0);
        write(ESC + "[3g\r\t");
        assertCursor(COLUMNS - 1, 0);
    }

    @Test
    public void testResetRestoresTabStops() {
        write(ESC + "[3g" + ESC + "[1;4H" + ESC + "H");
        display.reset();
        write("\t");
        assertCursor(8, 0);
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

    @Test
    public void testColorsAndEffects() {
        display.attach(screen);
        write(ESC + "[31;44ma" + ESC + "[97;103mb" + ESC + "[39;49mc" + ESC + "[2;3;4;5;9md" + ESC + "[22;23;24;25;29me");
        assertLines("abcde");
        assertColors(0xAA0000, 0x0000AA, 0);
        assertColors(0xFFFFFF, 0xFFFF55, 1);
        assertEquals(TextAttributes.DEFAULT, screen.attributes[0][2]);
        assertEquals(EnumSet.of(Effect.DIM, Effect.ITALIC, Effect.UNDERLINE, Effect.BLINK, Effect.STRIKETHROUGH),
                EnumSet.copyOf(screen.attributes[0][3].getEffects()));
        assertEquals(TextAttributes.DEFAULT, screen.attributes[0][4]);
    }

    @Test
    public void testColorsAreResetWithoutParameter() {
        display.attach(screen);
        write(ESC + "[1;7;31;44m" + ESC + "[ma" + ESC + "[31;0mb");
        assertEquals(TextAttributes.DEFAULT, screen.attributes[0][0]);
        assertEquals(TextAttributes.DEFAULT, screen.attributes[0][1]);
    }

    @Test
    public void testIndexedColors() {
        display.attach(screen);
        write(ESC + "[38;5;123;48;5;201ma" + ESC + "[38;5;16;48;5;231mb" + ESC + "[38;5;232;48;5;255mc");
        assertColors(0x87FFFF, 0xFF00FF, 0);
        assertColors(0x000000, 0xFFFFFF, 1);
        assertColors(0x080808, 0xEEEEEE, 2);
    }

    @Test
    public void testUnsupportedColorsKeepCurrentOne() {
        display.attach(screen);
        // Numbers of a direct color must not be taken as effects
        write(ESC + "[31m" + ESC + "[38;2;1;4;7ma" + ESC + "[38;5;256mb" + ESC + "[38;5mc" + ESC + "[38md");
        assertColors(0xAA0000, 0x000000, 0);
        assertTrue(screen.attributes[0][0].getEffects().isEmpty());
        assertColors(0xAA0000, 0x000000, 1);
        assertColors(0xAA0000, 0x000000, 3);
    }

    @Test
    public void testBoldBrightensColorOfCharacters() {
        display.attach(screen);
        write(ESC + "[1;31;44ma" + ESC + "[7mb" + ESC + "[27;22mc");
        assertColors(0xFF5555, 0x0000AA, 0);
        assertColors(0xAA0000, 0x5555FF, 1); // the screen exchanges the colors
        assertColors(0xAA0000, 0x0000AA, 2);
    }

    @Test
    public void testHiddenCharactersAreNotShown() {
        display.attach(screen);
        write("a" + ESC + "[8;41mb" + ESC + "[28mc");
        assertLines("a c");
        assertColors(0xAAAAAA, 0xAA0000, 1);
    }

    @Test
    public void testAttachCopiesColors() {
        write("a" + ESC + "[32mb");
        display.attach(screen);
        assertEquals(TextAttributes.DEFAULT, screen.attributes[0][0]);
        assertColors(0x00AA00, 0x000000, 1);
    }

    @Test
    public void testErasedAndScrolledRowsHaveDefaultColors() {
        display.attach(screen);
        write(ESC + "[41mabc" + ESC + "[1;2H" + ESC + "[K" + ESC + "[3;1H\n");
        assertEquals(TextAttributes.DEFAULT, screen.attributes[0][1]);
        assertEquals(TextAttributes.DEFAULT, screen.attributes[ROWS - 1][0]);
    }

    @Test
    public void testLineFeedScrollsOnlyInsideMargins() {
        display.attach(screen);
        write("1\n2\n3" + ESC + "[1;2r");
        assertCursor(0, 0);
        write(ESC + "[2;1H" + ESC + "D");
        assertLines("2", "", "3");
        assertCursor(0, 1);
    }

    @Test
    public void testReverseIndexScrollsOnlyInsideMargins() {
        display.attach(screen);
        write("1\n2\n3" + ESC + "[2;3r" + ESC + "[2;1H" + ESC + "M");
        assertLines("1", "", "2");
        write(ESC + "M" + ESC + "[H" + ESC + "M");
        assertLines("1");
        assertCursor(0, 0);
    }

    @Test
    public void testCursorBelowMarginsStaysOnScreen() {
        display.attach(screen);
        write("1\n2\n3" + ESC + "[1;2r" + ESC + "[3;1H\n\nx");
        assertLines("1", "2", "x");
        assertCursor(1, ROWS - 1);
    }

    @Test
    public void testInvalidMarginsAreIgnoredAndOmittedAreWholeScreen() {
        display.attach(screen);
        write("1\n2\n3" + ESC + "[1;2r" + ESC + "[2;2r");
        assertCursor(0, 0);
        write(ESC + "[2;1H\n");
        assertLines("2", "", "3");
        write(ESC + "[r" + ESC + "[3;1H\n");
        assertLines("", "3");
    }

    @Test
    public void testInsertAndDeleteLines() {
        display.attach(screen);
        write("1\n2\n3" + ESC + "[1;2H" + ESC + "[L");
        assertLines("", "1", "2");
        assertCursor(0, 0);
        write(ESC + "[2;1H" + ESC + "[M");
        assertLines("", "2");
        write(ESC + "[H" + ESC + "[99M");
        assertLines();
    }

    @Test
    public void testInsertAndDeleteLinesRespectMargins() {
        display.attach(screen);
        write("1\n2\n3" + ESC + "[1;2r" + ESC + "[L");
        assertLines("", "1", "3");
        write(ESC + "[M");
        assertLines("1", "", "3");
        write(ESC + "[3;1H" + ESC + "[M" + ESC + "[L");
        assertLines("1", "", "3");
    }

    @Test
    public void testInsertAndDeleteCharacters() {
        display.attach(screen);
        write("01234" + ESC + "[31m56789" + ESC + "[1;3H" + ESC + "[2@");
        assertLines("01  234567");
        assertCursor(2, 0);
        assertEquals(TextAttributes.DEFAULT, screen.attributes[0][2]);
        assertColors(0xAA0000, 0x000000, 7);
        write(ESC + "[3P");
        assertLines("0134567");
        assertColors(0xAA0000, 0x000000, 4);
        assertEquals(TextAttributes.DEFAULT, screen.attributes[0][7]);
        write(ESC + "[99@");
        assertLines("01");
        write(ESC + "[H" + ESC + "[99P");
        assertLines();
    }

    @Test
    public void testRestoreCursorRestoresColors() {
        display.attach(screen);
        write(ESC + "[31m" + ESC + "7" + ESC + "[0;42m" + ESC + "8a");
        assertColors(0xAA0000, 0x000000, 0);
    }

    @Test
    public void testResetForgetsColorsMarginsAndSavedCursor() {
        display.attach(screen);
        write("ab" + ESC + "[31m" + ESC + "7" + ESC + "[1;2r");
        display.reset();
        assertLines();
        write("1\n2\n3\n4");
        assertLines("2", "3", "4");
        assertEquals(TextAttributes.DEFAULT, screen.attributes[0][0]);
        write(ESC + "8x");
        assertLines("x", "3", "4");
        assertEquals(TextAttributes.DEFAULT, screen.attributes[0][0]);
    }

    @Test
    public void testSequencesOfOtherFunctionsAreIgnored() {
        display.attach(screen);
        write("ab" + ESC + "[>4;2m" + ESC + "(7" + ESC + "#8" + ESC + "[?1;2rc");
        assertLines("abc");
        assertEquals(TextAttributes.DEFAULT, screen.attributes[0][2]);
        write(ESC + "[?2J");
        assertLines();
    }

    @Test(expected = IllegalArgumentException.class)
    public void testSizeMustNotBeEmpty() {
        new Display(0, 1);
    }
}
