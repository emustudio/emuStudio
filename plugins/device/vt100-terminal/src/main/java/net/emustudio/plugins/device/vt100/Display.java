/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextScreen;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * Screen of the terminal. It interprets the written bytes as characters and VT100 control sequences, and keeps the
 * characters with their colors and effects, and the cursor. An attached text screen shows the same.
 * <p>
 * Supported are the control characters BS, HT, LF, VT, FF, CR, CAN, SUB, ESC, IND, NEL, HTS and RI, the escape sequences
 * IND, NEL, HTS, RI, DECSC and DECRC, and the control sequences CUU, CUD, CUF, CUB, CUP, HVP, ED, EL, ECH, ICH, DCH, IL,
 * DL, TBC, SGR and DECSTBM. Others are ignored.
 *
 * @see <a href="https://vt100.net/docs/vt220-rm/chapter4.html">VT220 Programmer Reference Manual, chapter 4</a>
 */
@ThreadSafe
public class Display {
    private static final TextAttributes BLANK = TextAttributes.DEFAULT; // attributes of erased characters
    private static final int TAB_SIZE = 8;

    private final int columns;
    private final int rows;

    @GuardedBy("this")
    private final char[][] lines;
    @GuardedBy("this")
    private final TextAttributes[][] attributes;
    @GuardedBy("this")
    private final Vt100StateMachine vt100 = new Vt100StateMachine(new Dispatcher());
    @GuardedBy("this")
    private int column;
    @GuardedBy("this")
    private int row;
    @GuardedBy("this")
    private boolean wrapPending; // the last column was written; the next character goes to the next line
    @GuardedBy("this")
    private GraphicRendition rendition = GraphicRendition.DEFAULT;
    @GuardedBy("this")
    private int savedColumn;
    @GuardedBy("this")
    private int savedRow;
    @GuardedBy("this")
    private GraphicRendition savedRendition = GraphicRendition.DEFAULT;
    @GuardedBy("this")
    private int topMargin; // the first scrolled row
    @GuardedBy("this")
    private int bottomMargin; // the last scrolled row, inclusive
    @GuardedBy("this")
    private final BitSet tabStops = new BitSet(); // columns
    @GuardedBy("this")
    private TextScreen screen;

    /**
     * Creates an empty screen.
     *
     * @param columns number of columns
     * @param rows    number of rows
     * @throws IllegalArgumentException if the size is less than 1x1
     */
    public Display(int columns, int rows) {
        if (columns < 1 || rows < 1) {
            throw new IllegalArgumentException("The terminal needs at least 1 column and 1 row");
        }
        this.columns = columns;
        this.rows = rows;
        this.bottomMargin = rows - 1;
        this.lines = new char[rows][columns];
        this.attributes = new TextAttributes[rows][columns];
        for (int r = 0; r < rows; r++) {
            Arrays.fill(lines[r], ' ');
            Arrays.fill(attributes[r], BLANK);
        }
        setDefaultTabStops();
    }

    public int getColumns() {
        return columns;
    }

    public int getRows() {
        return rows;
    }

    /**
     * Shows the content in a text screen, now and after every change.
     *
     * @param screen text screen of the same size
     */
    public synchronized void attach(TextScreen screen) {
        this.screen = screen;
        screen.clear(BLANK);
        for (int r = 0; r < rows; r++) {
            showRow(r, 0);
        }
        screen.cursor(column, row);
    }

    /**
     * Writes a byte: a character or a part of a control sequence.
     *
     * @param data byte
     */
    public synchronized void write(byte data) {
        int oldColumn = column;
        int oldRow = row;
        vt100.accept(data & 0xFF);
        if (screen != null && (column != oldColumn || row != oldRow)) {
            screen.cursor(column, row);
        }
    }

    /**
     * Returns to the initial state: clears the screen, and forgets colors, effects, margins, tab stops and the
     * saved cursor.
     */
    public synchronized void reset() {
        rendition = GraphicRendition.DEFAULT;
        savedRendition = GraphicRendition.DEFAULT;
        savedColumn = 0;
        savedRow = 0;
        topMargin = 0;
        bottomMargin = rows - 1;
        setDefaultTabStops();
        clear();
    }

    /**
     * Clears the screen and moves the cursor home. An unfinished control sequence is forgotten.
     */
    public synchronized void clear() {
        vt100.cancel();
        erase(0, 0, rows - 1, columns - 1);
        moveTo(0, 0);
        if (screen != null) {
            screen.cursor(0, 0);
        }
    }

    /**
     * Returns the text of a row without trailing spaces.
     *
     * @param row row number, from 0
     * @return text
     */
    public synchronized String getLine(int row) {
        char[] line = lines[row];
        int end = line.length;
        while (end > 0 && line[end - 1] == ' ') {
            end--;
        }
        return new String(line, 0, end);
    }

    public synchronized int getCursorColumn() {
        return column;
    }

    public synchronized int getCursorRow() {
        return row;
    }

    @GuardedBy("this")
    private void print(char character) {
        if (wrapPending) {
            column = 0;
            lineFeed();
        }
        lines[row][column] = rendition.isHidden() ? ' ' : character;
        attributes[row][column] = rendition.getAttributes();
        if (screen != null) {
            screen.put(column, row, lines[row][column], attributes[row][column]);
        }
        if (column < columns - 1) {
            column++;
        } else {
            wrapPending = true;
        }
    }

    @GuardedBy("this")
    private void moveTo(int newColumn, int newRow) {
        column = Math.max(0, Math.min(columns - 1, newColumn));
        row = Math.max(0, Math.min(rows - 1, newRow));
        wrapPending = false;
    }

    @GuardedBy("this")
    private void lineFeed() {
        if (row == bottomMargin) {
            scroll(topMargin, bottomMargin, 1);
        } else if (row < rows - 1) {
            row++;
        }
        wrapPending = false;
    }

    @GuardedBy("this")
    private void reverseLineFeed() {
        if (row == topMargin) {
            scroll(topMargin, bottomMargin, -1);
        } else if (row > 0) {
            row--;
        }
        wrapPending = false;
    }

    /**
     * Scrolls rows of an area. Rows which leave the area are lost, and new rows are blank.
     *
     * @param firstRow first row of the area
     * @param lastRow  last row of the area, inclusive
     * @param count    how many rows to move; positive moves the text up, negative down
     */
    @GuardedBy("this")
    private void scroll(int firstRow, int lastRow, int count) {
        int height = lastRow - firstRow + 1;
        int moved = Math.min(height, Math.abs(count));
        // Rows are rotated, so those which leave the area are used as the new ones
        int distance = (count > 0) ? -moved : moved;
        Collections.rotate(Arrays.asList(lines).subList(firstRow, lastRow + 1), distance);
        Collections.rotate(Arrays.asList(attributes).subList(firstRow, lastRow + 1), distance);
        int firstBlank = (count > 0) ? lastRow - moved + 1 : firstRow;
        for (int r = firstBlank; r < firstBlank + moved; r++) {
            Arrays.fill(lines[r], ' ');
            Arrays.fill(attributes[r], BLANK);
        }
        if (screen != null) {
            screen.scroll(firstRow, lastRow, (count > 0) ? moved : -moved, BLANK);
        }
    }

    /**
     * Moves the rest of the row from the cursor to the right, and blanks the freed characters.
     */
    @GuardedBy("this")
    private void insertCharacters(int count) {
        int inserted = Math.min(count, columns - column);
        int kept = columns - column - inserted;
        System.arraycopy(lines[row], column, lines[row], column + inserted, kept);
        System.arraycopy(attributes[row], column, attributes[row], column + inserted, kept);
        blankCharacters(column, column + inserted);
    }

    /**
     * Deletes characters from the cursor, and moves the rest of the row to the left.
     */
    @GuardedBy("this")
    private void deleteCharacters(int count) {
        int deleted = Math.min(count, columns - column);
        int kept = columns - column - deleted;
        System.arraycopy(lines[row], column + deleted, lines[row], column, kept);
        System.arraycopy(attributes[row], column + deleted, attributes[row], column, kept);
        blankCharacters(column + kept, columns);
    }

    @GuardedBy("this")
    private void blankCharacters(int from, int to) {
        Arrays.fill(lines[row], from, to, ' ');
        Arrays.fill(attributes[row], from, to, BLANK);
        wrapPending = false;
        showRow(row, column);
    }

    /**
     * Inserts or deletes rows at the cursor. Rows out of the margins do not move.
     *
     * @param count how many rows to delete; negative inserts rows
     */
    @GuardedBy("this")
    private void deleteLines(int count) {
        if (row >= topMargin && row <= bottomMargin) {
            scroll(row, bottomMargin, count);
            moveTo(0, row);
        }
    }

    @GuardedBy("this")
    private void setDefaultTabStops() {
        tabStops.clear();
        for (int c = TAB_SIZE; c < columns; c += TAB_SIZE) {
            tabStops.set(c);
        }
    }

    /**
     * Moves the cursor to the next tab stop, or to the last column if there is none.
     */
    @GuardedBy("this")
    private void tab() {
        int next = tabStops.nextSetBit(column + 1);
        moveTo((next < 0) ? columns - 1 : next, row);
    }

    @GuardedBy("this")
    private void clearTabStops(int mode) {
        if (mode == 0) {
            tabStops.clear(column);
        } else if (mode == 3) {
            tabStops.clear();
        }
    }

    @GuardedBy("this")
    private void setMargins(int top, int bottom) {
        int last = Math.min(rows - 1, bottom);
        if (top < last) {
            topMargin = top;
            bottomMargin = last;
        }
        moveTo(0, 0);
    }

    @GuardedBy("this")
    private void showRow(int row, int firstColumn) {
        if (screen != null) {
            for (int c = firstColumn; c < columns; c++) {
                screen.put(c, row, lines[row][c], attributes[row][c]);
            }
        }
    }

    /**
     * Erases characters from the first position to the last one, inclusive, as they are read.
     */
    @GuardedBy("this")
    private void erase(int firstRow, int firstColumn, int lastRow, int lastColumn) {
        for (int r = firstRow; r <= lastRow; r++) {
            int from = (r == firstRow) ? firstColumn : 0;
            int to = (r == lastRow) ? lastColumn : columns - 1;
            if (from <= to) {
                Arrays.fill(lines[r], from, to + 1, ' ');
                Arrays.fill(attributes[r], from, to + 1, BLANK);
                if (screen != null) {
                    screen.put(from, r, " ".repeat(to - from + 1), BLANK);
                }
            }
        }
    }

    private static int param(List<Integer> params, int index, int defaultValue) {
        return (params.size() > index && params.get(index) != 0) ? params.get(index) : defaultValue;
    }

    // Called by the state machine, so it holds the lock of the display
    private final class Dispatcher implements Vt100StateMachine.Vt100Dispatcher {

        @Override
        public void execute(int data) {
            switch (data) {
                case 0x08: // Backspace
                    moveTo(column - 1, row);
                    break;
                case 0x09: // Horizontal tab
                    tab();
                    break;
                case 0x0A: // Line feed, with carriage return
                case 0x0B: // Vertical tab
                case 0x0C: // Form feed
                case 0x85: // Next line
                    column = 0;
                    lineFeed();
                    break;
                case 0x0D: // Carriage return
                    moveTo(0, row);
                    break;
                case 0x1A: // Substitute: shows a reverse question mark
                    print('¿');
                    break;
                case 0x84: // Index
                    lineFeed();
                    break;
                case 0x88: // Horizontal tab set
                    tabStops.set(column);
                    break;
                case 0x8D: // Reverse index
                    reverseLineFeed();
                    break;
                default:
                    break;
            }
        }

        @Override
        public void print(int data) {
            Display.this.print((char) data);
        }

        @Override
        public void escDispatch(int data, List<Integer> collected) {
            if (!collected.isEmpty()) {
                return; // another function, e.g. a selection of a character set
            }
            switch (data) {
                case 0x44: // IND
                    lineFeed();
                    break;
                case 0x45: // NEL
                    column = 0;
                    lineFeed();
                    break;
                case 0x48: // HTS
                    tabStops.set(column);
                    break;
                case 0x4D: // RI
                    reverseLineFeed();
                    break;
                case 0x37: // DECSC
                    savedColumn = column;
                    savedRow = row;
                    savedRendition = rendition;
                    break;
                case 0x38: // DECRC
                    moveTo(savedColumn, savedRow);
                    rendition = savedRendition;
                    break;
                default:
                    break;
            }
        }

        @Override
        public void csiDispatch(int data, List<Integer> collected, List<Integer> params) {
            if (!collected.isEmpty() && data != 0x4A && data != 0x4B) {
                return; // another function; only the private ED and EL (DECSED, DECSEL) do the same
            }
            switch (data) {
                case 0x40: // ICH
                    insertCharacters(param(params, 0, 1));
                    break;
                case 0x41: // CUU
                    moveTo(column, row - param(params, 0, 1));
                    break;
                case 0x42: // CUD
                    moveTo(column, row + param(params, 0, 1));
                    break;
                case 0x43: // CUF
                    moveTo(column + param(params, 0, 1), row);
                    break;
                case 0x44: // CUB
                    moveTo(column - param(params, 0, 1), row);
                    break;
                case 0x48: // CUP
                case 0x66: // HVP
                    moveTo(param(params, 1, 1) - 1, param(params, 0, 1) - 1);
                    break;
                case 0x4A: // ED
                    eraseInDisplay(params.isEmpty() ? 0 : params.get(0));
                    break;
                case 0x4B: // EL
                    eraseInLine(params.isEmpty() ? 0 : params.get(0));
                    break;
                case 0x4C: // IL
                    deleteLines(-param(params, 0, 1));
                    break;
                case 0x4D: // DL
                    deleteLines(param(params, 0, 1));
                    break;
                case 0x50: // DCH
                    deleteCharacters(param(params, 0, 1));
                    break;
                case 0x58: // ECH
                    erase(row, column, row, Math.min(columns - 1, column + param(params, 0, 1) - 1));
                    break;
                case 0x67: // TBC
                    clearTabStops(params.isEmpty() ? 0 : params.get(0));
                    break;
                case 0x6D: // SGR
                    rendition = rendition.select(params);
                    break;
                case 0x72: // DECSTBM
                    setMargins(param(params, 0, 1) - 1, param(params, 1, rows) - 1);
                    break;
                default:
                    break;
            }
        }

        @Override
        public Consumer<Integer> hook(int data, List<Integer> collected, List<Integer> params) {
            return ignored -> {
            };
        }

        @Override
        public void unhook(int data) {
        }

        @Override
        public Consumer<Integer> oscStart(int data) {
            return ignored -> {
            };
        }

        @Override
        public void oscEnd(int data) {
        }

        private void eraseInDisplay(int mode) {
            switch (mode) {
                case 0:
                    erase(row, column, rows - 1, columns - 1);
                    break;
                case 1:
                    erase(0, 0, row, column);
                    break;
                case 2:
                    erase(0, 0, rows - 1, columns - 1);
                    break;
                default:
                    break;
            }
        }

        private void eraseInLine(int mode) {
            switch (mode) {
                case 0:
                    erase(row, column, row, columns - 1);
                    break;
                case 1:
                    erase(row, 0, row, column);
                    break;
                case 2:
                    erase(row, 0, row, columns - 1);
                    break;
                default:
                    break;
            }
        }
    }
}
