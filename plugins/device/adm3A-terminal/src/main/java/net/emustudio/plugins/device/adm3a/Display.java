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

import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextScreen;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Arrays;

/**
 * Screen of the ADM-3A terminal. It interprets the written bytes as characters and ADM-3A control codes, and keeps the
 * characters and the cursor. An attached text screen shows the same.
 * <p>
 * Control codes:
 * <ul>
 *     <li>ENQ (0x05) prints the "here is" message</li>
 *     <li>BS (0x08) moves the cursor left, VT (0x0B) up, FF (0x0C) right; they stop at the edge</li>
 *     <li>LF (0x0A) moves the cursor down, and scrolls at the last row</li>
 *     <li>CR (0x0D) moves the cursor to the first column</li>
 *     <li>SUB (0x1A) clears the screen, RS (0x1E) moves the cursor home</li>
 *     <li>ESC = row col (row and col plus 0x20) moves the cursor</li>
 * </ul>
 * Other control codes and DEL are ignored. A character in the last column moves the cursor to the next line.
 */
@ThreadSafe
public class Display {
    public static final int COLUMNS = 80;
    public static final int ROWS = 24;
    static final String HERE_IS = "LSI ADM-3A Terminal";

    private static final TextAttributes ATTRIBUTES = TextAttributes.DEFAULT.withForeground(0xFFFFFF);
    private static final int ENQ = 0x05;
    private static final int BS = 0x08;
    private static final int LF = 0x0A;
    private static final int VT = 0x0B;
    private static final int FF = 0x0C;
    private static final int CR = 0x0D;
    private static final int SUB = 0x1A;
    private static final int ESC = 0x1B;
    private static final int RS = 0x1E;
    private static final int DEL = 0x7F;
    private static final int COORDINATE_OFFSET = 0x20;

    private enum Escape {
        NONE, EQUALS, ROW, COLUMN
    }

    @GuardedBy("this")
    private final char[][] lines = new char[ROWS][COLUMNS];
    @GuardedBy("this")
    private int column;
    @GuardedBy("this")
    private int row;
    @GuardedBy("this")
    private Escape escape = Escape.NONE;
    @GuardedBy("this")
    private int escapeRow;
    @GuardedBy("this")
    private TextScreen screen;

    public Display() {
        for (char[] line : lines) {
            Arrays.fill(line, ' ');
        }
    }

    /**
     * Shows the content in a text screen, now and after every change.
     *
     * @param screen text screen of the size {@value #COLUMNS}x{@value #ROWS}
     */
    public synchronized void attach(TextScreen screen) {
        this.screen = screen;
        screen.clear(ATTRIBUTES);
        for (int r = 0; r < ROWS; r++) {
            screen.put(0, r, new String(lines[r]), ATTRIBUTES);
        }
        screen.cursor(column, row);
    }

    /**
     * Writes a byte: a character, a control code or a part of the cursor sequence.
     *
     * @param data byte
     */
    public synchronized void write(byte data) {
        int oldColumn = column;
        int oldRow = row;
        int value = data & 0xFF;
        if (escape == Escape.NONE || !continueEscape(value)) {
            interpret(value);
        }
        if (screen != null && (column != oldColumn || row != oldRow)) {
            screen.cursor(column, row);
        }
    }

    /**
     * Clears the screen and moves the cursor home. An unfinished cursor sequence is forgotten.
     */
    public synchronized void clear() {
        escape = Escape.NONE;
        for (char[] line : lines) {
            Arrays.fill(line, ' ');
        }
        column = 0;
        row = 0;
        if (screen != null) {
            screen.clear(ATTRIBUTES);
            screen.cursor(0, 0);
        }
    }

    /**
     * Moves all rows one up; the last row becomes empty. The cursor stays.
     */
    public synchronized void rollLine() {
        char[] freed = lines[0];
        System.arraycopy(lines, 1, lines, 0, ROWS - 1);
        Arrays.fill(freed, ' ');
        lines[ROWS - 1] = freed;
        if (screen != null) {
            screen.scroll(0, ROWS - 1, 1, ATTRIBUTES);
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
    private void interpret(int value) {
        switch (value) {
            case ENQ:
                for (char c : HERE_IS.toCharArray()) {
                    print(c);
                }
                break;
            case BS:
                column = Math.max(0, column - 1);
                break;
            case LF:
                lineFeed();
                break;
            case VT:
                row = Math.max(0, row - 1);
                break;
            case FF:
                column = Math.min(COLUMNS - 1, column + 1);
                break;
            case CR:
                column = 0;
                break;
            case SUB:
                clear();
                break;
            case ESC:
                escape = Escape.EQUALS;
                break;
            case RS:
                column = 0;
                row = 0;
                break;
            default:
                if (value >= ' ' && value != DEL) {
                    print((char) value);
                }
                break;
        }
    }

    /**
     * Continues the cursor sequence.
     *
     * @return false if the byte does not belong to the sequence; the sequence is cancelled then
     */
    @GuardedBy("this")
    private boolean continueEscape(int value) {
        switch (escape) {
            case EQUALS:
                if (value == '=') {
                    escape = Escape.ROW;
                    return true;
                }
                break;
            case ROW:
                if (isCoordinate(value)) {
                    escapeRow = value - COORDINATE_OFFSET;
                    escape = Escape.COLUMN;
                    return true;
                }
                break;
            case COLUMN:
                if (isCoordinate(value)) {
                    row = Math.min(ROWS - 1, escapeRow);
                    column = Math.min(COLUMNS - 1, value - COORDINATE_OFFSET);
                    escape = Escape.NONE;
                    return true;
                }
                break;
            default:
                break;
        }
        escape = Escape.NONE;
        return false;
    }

    private static boolean isCoordinate(int value) {
        return value >= COORDINATE_OFFSET && value < COORDINATE_OFFSET + COLUMNS;
    }

    @GuardedBy("this")
    private void print(char character) {
        lines[row][column] = character;
        if (screen != null) {
            screen.put(column, row, character, ATTRIBUTES);
        }
        column++;
        if (column == COLUMNS) {
            column = 0;
            lineFeed();
        }
    }

    @GuardedBy("this")
    private void lineFeed() {
        if (row < ROWS - 1) {
            row++;
        } else {
            rollLine();
        }
    }
}
