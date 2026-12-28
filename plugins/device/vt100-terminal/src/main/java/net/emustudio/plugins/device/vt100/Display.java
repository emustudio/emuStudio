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
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextScreen;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * Screen of the terminal. It interprets the written bytes as characters and VT100 control sequences, and keeps the
 * characters and the cursor. An attached text screen shows the same.
 * <p>
 * Supported are the control characters BS, HT, LF, VT, FF, CR, CAN, SUB, ESC, IND, NEL and RI, the escape sequences IND,
 * NEL, RI, DECSC and DECRC, and the control sequences CUU, CUD, CUF, CUB, CUP, HVP, ED, EL and ECH. Others are ignored.
 *
 * @see <a href="https://vt100.net/docs/vt220-rm/chapter4.html">VT220 Programmer Reference Manual, chapter 4</a>
 */
@ThreadSafe
public class Display {
    private static final TextAttributes ATTRIBUTES = TextAttributes.DEFAULT;
    private static final int TAB_SIZE = 8;

    private final int columns;
    private final int rows;

    @GuardedBy("this")
    private final char[][] lines;
    @GuardedBy("this")
    private final Vt100StateMachine vt100 = new Vt100StateMachine(new Dispatcher());
    @GuardedBy("this")
    private int column;
    @GuardedBy("this")
    private int row;
    @GuardedBy("this")
    private boolean wrapPending; // the last column was written; the next character goes to the next line
    @GuardedBy("this")
    private int savedColumn;
    @GuardedBy("this")
    private int savedRow;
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
        this.lines = new char[rows][columns];
        for (char[] line : lines) {
            Arrays.fill(line, ' ');
        }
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
        screen.clear(ATTRIBUTES);
        for (int r = 0; r < rows; r++) {
            screen.put(0, r, new String(lines[r]), ATTRIBUTES);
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
        lines[row][column] = character;
        if (screen != null) {
            screen.put(column, row, character, ATTRIBUTES);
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
        if (row < rows - 1) {
            row++;
        } else {
            scroll(1);
        }
        wrapPending = false;
    }

    @GuardedBy("this")
    private void reverseLineFeed() {
        if (row > 0) {
            row--;
        } else {
            scroll(-1);
        }
        wrapPending = false;
    }

    /**
     * Scrolls the screen by one row.
     *
     * @param direction 1 moves rows up, -1 down
     */
    @GuardedBy("this")
    private void scroll(int direction) {
        char[] freed;
        if (direction > 0) {
            freed = lines[0];
            System.arraycopy(lines, 1, lines, 0, rows - 1);
            lines[rows - 1] = freed;
        } else {
            freed = lines[rows - 1];
            System.arraycopy(lines, 0, lines, 1, rows - 1);
            lines[0] = freed;
        }
        Arrays.fill(freed, ' ');
        if (screen != null) {
            screen.scroll(0, rows - 1, direction, ATTRIBUTES);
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
                if (screen != null) {
                    screen.put(from, r, " ".repeat(to - from + 1), ATTRIBUTES);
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
                case 0x09: // Horizontal tab: to the next tab stop, without wrapping
                    moveTo((column / TAB_SIZE + 1) * TAB_SIZE, row);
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
                case 0x18: // Cancel
                case 0x1B: // Escape
                    vt100.cancel();
                    break;
                case 0x1A: // Substitute: cancels a sequence and shows a reverse question mark
                    vt100.cancel();
                    print('¿');
                    break;
                case 0x84: // Index
                    lineFeed();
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
            switch (data) {
                case 0x44: // IND
                    lineFeed();
                    break;
                case 0x45: // NEL
                    column = 0;
                    lineFeed();
                    break;
                case 0x4D: // RI
                    reverseLineFeed();
                    break;
                case 0x37: // DECSC
                    savedColumn = column;
                    savedRow = row;
                    break;
                case 0x38: // DECRC
                    moveTo(savedColumn, savedRow);
                    break;
                default:
                    break;
            }
        }

        @Override
        public void csiDispatch(int data, List<Integer> collected, List<Integer> params) {
            switch (data) {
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
                case 0x58: // ECH
                    erase(row, column, row, Math.min(columns - 1, column + param(params, 0, 1) - 1));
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
