/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import org.junit.Test;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

import static net.emustudio.plugins.device.vt100.VideoAttribute.*;
import static org.junit.Assert.*;

public class DisplayTest {
    private static final String ESC = "\u001B";
    private static final String CSI = ESC + "[";
    private static final String NUMBERED_LINES = "1\n2\n3\n4\n5";
    private static final String THREE_FULL_LINES = "abcdefghij" + "ABCDEFGHIJ" + "0123456789";

    private final Display display = new Display(10, 5);

    @Test
    public void printsTextAtCursorAndAdvancesCursor() {
        write("Hi");

        assertEquals(List.of("Hi", "", "", "", ""), rows());
        assertEquals(new Point(2, 0), cursor());
    }

    @Test
    public void printingPastLastColumnWrapsToNextLine() {
        write("0123456789X");

        assertEquals(List.of("0123456789", "X", "", "", ""), rows());
        assertEquals(new Point(1, 1), cursor());
    }

    @Test
    public void lineFeedStartsNewLineAndScrollsScreenAtBottom() {
        write(NUMBERED_LINES + "\n6");

        assertEquals(List.of("2", "3", "4", "5", "6"), rows());
        assertEquals(new Point(1, 4), cursor());
    }

    @Test
    public void wrappingOnBottomLineScrollsScreen() {
        write("\n\n\n\n0123456789X");

        assertEquals(List.of("", "", "", "0123456789", "X"), rows());
    }

    @Test
    public void carriageReturnReturnsToStartOfSameLine() {
        write("\nAB\rC");

        assertEquals("CB", rows().get(1));
        assertEquals(new Point(1, 1), cursor());
    }

    @Test
    public void backspaceStopsAtFirstColumn() {
        write("A\b\b");

        assertEquals(new Point(0, 0), cursor());
    }

    @Test
    public void tabMovesFourColumnsAndStopsAtLastColumn() {
        write("\t");
        assertEquals(new Point(4, 0), cursor());

        write("\t\t");
        assertEquals(new Point(9, 0), cursor());
    }

    @Test
    public void enquiryPrintsAnswerback() {
        Display wide = new Display(20, 1);

        wide.write((byte) 0x05);

        assertEquals("answerback          ", new String(wide.frame().characters));
    }

    @Test
    public void deleteAndNonAsciiBytesAreNotPrinted() {
        write("A\u007F\u00E9B");

        assertEquals("AB", rows().get(0));
    }

    @Test
    public void indexKeepsColumnWhileNextLineReturnsCarriage() {
        write("AB" + ESC + "D");
        assertEquals(new Point(2, 1), cursor());

        write(ESC + "E");
        assertEquals(new Point(0, 2), cursor());
    }

    @Test
    public void reverseIndexMovesUpThenScrollsScreenDownOnTopLine() {
        write("1\n2" + ESC + "M");
        assertEquals(new Point(1, 0), cursor());

        write(ESC + "M");
        assertEquals(List.of("", "1", "2", "", ""), rows());
        assertEquals(new Point(1, 0), cursor());
    }

    @Test
    public void restoreCursorReturnsToSavedPositionAndAttribute() {
        write(CSI + "31m" + "AB" + ESC + "7" + CSI + "0m" + CSI + "4;5H");

        write(ESC + "8" + "C");

        assertEquals("ABC", rows().get(0));
        assertEquals(new Color(0xAA0000), foregroundColor(attributeAt(2, 0)));
    }

    @Test
    public void restoreCursorStaysOnScreenAfterResize() {
        write(CSI + "5;10H" + ESC + "7");
        display.setSize(4, 2);

        write(ESC + "8");

        assertEquals(new Point(3, 1), cursor());
    }

    @Test
    public void escapeSequencesWithIntermediatesAreIgnored() {
        write("AB" + ESC + "7" + "CD");

        write(ESC + "#8" + ESC + "(B");

        assertEquals("ABCD", rows().get(0));
        assertEquals(new Point(4, 0), cursor());
    }

    @Test
    public void cursorMovesByCountOrByOneWithoutCount() {
        write(CSI + "3B" + CSI + "4C");
        assertEquals(new Point(4, 3), cursor());

        write(CSI + "A" + CSI + "D");
        assertEquals(new Point(3, 2), cursor());
    }

    @Test
    public void cursorMovesStopAtScreenEdges() {
        write(CSI + "99A" + CSI + "99D");
        assertEquals(new Point(0, 0), cursor());

        write(CSI + "99B" + CSI + "99C");
        assertEquals(new Point(9, 4), cursor());
    }

    @Test
    public void cursorPositionIsOneBasedRowThenColumn() {
        write(CSI + "3;4H");
        assertEquals(new Point(3, 2), cursor());

        write(CSI + "2;5f");
        assertEquals(new Point(4, 1), cursor());

        write(CSI + "H");
        assertEquals(new Point(0, 0), cursor());
    }

    @Test
    public void zeroOrMissingParametersMeanDefaults() {
        write(CSI + ";5H");
        assertEquals(new Point(4, 0), cursor());

        write(CSI + "3;H");
        assertEquals(new Point(0, 2), cursor());

        write(CSI + "0;0H");
        assertEquals(new Point(0, 0), cursor());
    }

    @Test
    public void cursorPositionIsClampedToScreen() {
        write(CSI + "99;99H");

        assertEquals(new Point(9, 4), cursor());
    }

    @Test
    public void oversizedParameterIsCapped() {
        write(CSI + "99999999999C");

        assertEquals(new Point(9, 0), cursor());
    }

    @Test
    public void eraseInLineClearsFromCursorToEnd() {
        write(THREE_FULL_LINES + CSI + "2;5H");

        write(CSI + "K");

        assertEquals(List.of("abcdefghij", "ABCD", "0123456789", "", ""), rows());
        assertEquals(new Point(4, 1), cursor());
    }

    @Test
    public void eraseInLineClearsFromStartToCursor() {
        write(THREE_FULL_LINES + CSI + "2;5H");

        write(CSI + "1K");

        assertEquals("     FGHIJ", rows().get(1));
    }

    @Test
    public void eraseInLineClearsWholeLine() {
        write(THREE_FULL_LINES + CSI + "2;5H");

        write(CSI + "2K");

        assertEquals(List.of("abcdefghij", "", "0123456789", "", ""), rows());
    }

    @Test
    public void eraseInDisplayClearsFromCursorToEnd() {
        write(THREE_FULL_LINES + CSI + "2;5H");

        write(CSI + "J");

        assertEquals(List.of("abcdefghij", "ABCD", "", "", ""), rows());
    }

    @Test
    public void eraseInDisplayClearsFromStartToCursor() {
        write(THREE_FULL_LINES + CSI + "2;5H");

        write(CSI + "1J");

        assertEquals(List.of("", "     FGHIJ", "0123456789", "", ""), rows());
    }

    @Test
    public void eraseInDisplayClearsWholeScreenAndKeepsCursor() {
        write(THREE_FULL_LINES + CSI + "2;5H");

        write(CSI + "2J");

        assertEquals(List.of("", "", "", "", ""), rows());
        assertEquals(new Point(4, 1), cursor());
    }

    @Test
    public void erasedCellsGetDefaultAttribute() {
        write(CSI + "7m" + "AB" + CSI + "H");

        write(CSI + "K");

        assertEquals(DEFAULT, attributeAt(0, 0));
    }

    @Test
    public void insertCharactersShiftsRestOfLineRight() {
        write("ABCDEFGHIJ" + CSI + "1;3H");

        write(CSI + "2@");

        assertEquals("AB  CDEFGH", rows().get(0));
        assertEquals(new Point(2, 0), cursor());
    }

    @Test
    public void deleteCharactersShiftsRestOfLineLeft() {
        write("ABCDEFGHIJ" + CSI + "1;3H");

        write(CSI + "2P");

        assertEquals("ABEFGHIJ", rows().get(0));
    }

    @Test
    public void eraseCharactersBlanksWithoutShifting() {
        write("ABCDEFGHIJ" + CSI + "1;3H");

        write(CSI + "2X");

        assertEquals("AB  EFGHIJ", rows().get(0));
    }

    @Test
    public void characterEditsStopAtEndOfLine() {
        write(THREE_FULL_LINES + CSI + "1;3H");

        write(CSI + "99@" + CSI + "2;3H" + CSI + "99P" + CSI + "3;3H" + CSI + "99X");

        assertEquals(List.of("ab", "AB", "01", "", ""), rows());
    }

    @Test
    public void insertLinesPushesLinesDownFromCursorLine() {
        write(NUMBERED_LINES + CSI + "2;3H");

        write(CSI + "2L");

        assertEquals(List.of("1", "", "", "2", "3"), rows());
        assertEquals(new Point(0, 1), cursor());
    }

    @Test
    public void deleteLinesPullsLinesUpToCursorLine() {
        write(NUMBERED_LINES + CSI + "2;3H");

        write(CSI + "2M");

        assertEquals(List.of("1", "4", "5", "", ""), rows());
        assertEquals(new Point(0, 1), cursor());
    }

    @Test
    public void settingScrollingRegionMovesCursorHome() {
        write("AB");

        write(CSI + "2;4r");

        assertEquals(new Point(0, 0), cursor());
    }

    @Test
    public void lineFeedOnBottomMarginScrollsOnlyScrollingRegion() {
        write(NUMBERED_LINES + CSI + "2;4r" + CSI + "4;1H");

        write("\n");

        assertEquals(List.of("1", "3", "4", "", "5"), rows());
        assertEquals(new Point(0, 3), cursor());
    }

    @Test
    public void reverseIndexOnTopMarginScrollsOnlyScrollingRegion() {
        write(NUMBERED_LINES + CSI + "2;4r" + CSI + "2;1H");

        write(ESC + "M");

        assertEquals(List.of("1", "", "2", "3", "5"), rows());
    }

    @Test
    public void lineFeedBelowScrollingRegionMovesDownWithoutScrolling() {
        write(NUMBERED_LINES + CSI + "1;2r" + CSI + "4;1H");

        write("\n\nX");

        assertEquals(List.of("1", "2", "3", "4", "X"), rows());
        assertEquals(new Point(1, 4), cursor());
    }

    @Test
    public void invalidScrollingRegionIsIgnored() {
        write(NUMBERED_LINES + CSI + "4;2r" + CSI + "5;1H");

        write("\n");

        assertEquals(List.of("2", "3", "4", "5", ""), rows());
    }

    @Test
    public void printedCharactersKeepAttributeSelectedBeforeThem() {
        write(CSI + "1;31m" + "A" + CSI + "m" + "B");

        assertTrue(has(attributeAt(0, 0), BOLD));
        assertEquals(new Color(0xFF5555), foregroundColor(attributeAt(0, 0)));
        assertEquals(DEFAULT, attributeAt(1, 0));
    }

    @Test
    public void privateAndIntermediateCsiSequencesAreIgnored() {
        write(CSI + ">4;2m" + CSI + "?25h" + CSI + "1 q" + "A");

        assertEquals("A", rows().get(0));
        assertEquals(DEFAULT, attributeAt(0, 0));
        assertEquals(new Point(1, 0), cursor());
    }

    @Test
    public void controlStringsAreSwallowedUntilStringTerminator() {
        write(ESC + "]0;title" + ESC + "\\" + "A");
        write(ESC + "P1;2|data" + ESC + "\\" + "B");
        write("\u009Dosc\u009C" + "C");

        assertEquals("ABC", rows().get(0));
    }

    @Test
    public void cancelAndSubstituteAbortSequenceWithoutPrinting() {
        write(CSI + "5\u0018" + "A");
        write(CSI + "5\u001A" + "B");

        assertEquals("AB", rows().get(0));
        assertEquals(new Point(2, 0), cursor());
    }

    @Test
    public void controlCharactersInsideSequenceAreExecuted() {
        write("AB" + CSI + "\r" + "1C");

        assertEquals(new Point(1, 0), cursor());
    }

    @Test
    public void escapeRestartsInterruptedSequence() {
        write(CSI + "5;" + CSI + "2C");

        assertEquals(new Point(2, 0), cursor());
    }

    @Test
    public void eightBitControlsActLikeTheirSevenBitForms() {
        write("A\u0084");
        assertEquals(new Point(1, 1), cursor());

        write("\u0085");
        assertEquals(new Point(0, 2), cursor());

        write("\u008D");
        assertEquals(new Point(0, 1), cursor());

        write("\u009B3C");
        assertEquals(new Point(3, 1), cursor());
    }

    @Test
    public void resetClearsScreenAndAttributeAndHomesCursor() {
        write(CSI + "31m" + "AB");

        display.reset();
        write("C");

        assertEquals(List.of("C", "", "", "", ""), rows());
        assertEquals(DEFAULT, attributeAt(0, 0));
        assertEquals(new Point(1, 0), cursor());
    }

    @Test
    public void resetDiscardsIncompleteSequence() {
        write(CSI + "5;");

        display.reset();
        write("H");

        assertEquals("H", rows().get(0));
        assertEquals(new Point(1, 0), cursor());
    }

    @Test
    public void resizingClearsScreenAndHomesCursor() {
        write("AB");

        display.setSize(4, 2);

        assertEquals(List.of("", ""), rows());
        assertEquals(4, display.frame().columns);
        assertEquals(new Point(0, 0), cursor());
    }

    @Test
    public void resizingToSameSizeKeepsContent() {
        write("AB");

        display.setSize(10, 5);

        assertEquals("AB", rows().get(0));
        assertEquals(new Point(2, 0), cursor());
    }

    private void write(String text) {
        for (char c : text.toCharArray()) {
            display.write((byte) c);
        }
    }

    private List<String> rows() {
        Display.Frame frame = display.frame();
        List<String> rows = new ArrayList<>();
        for (int row = 0; row < frame.rows; row++) {
            rows.add(new String(frame.characters, row * frame.columns, frame.columns).stripTrailing());
        }
        return rows;
    }

    private Point cursor() {
        return display.frame().cursor;
    }

    private int attributeAt(int column, int row) {
        Display.Frame frame = display.frame();
        return frame.attributes[row * frame.columns + column];
    }
}
