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
package net.emustudio.plugins.memory.ssem.gui;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.memory.ssem.MemoryContextImpl;

import java.util.Objects;
import java.util.Set;

/**
 * Lines of the memory as rows: the line number, 32 bits, and the word as a hexadecimal number, a decimal number and
 * 4 characters.
 */
public class MemoryTableModel implements TableModel {
    public static final int COLUMN_LINE = 0;
    public static final int COLUMN_FIRST_BIT = 1;
    public static final int COLUMN_HEX = COLUMN_FIRST_BIT + 32;
    public static final int COLUMN_DEC = COLUMN_HEX + 1;
    public static final int COLUMN_CHAR = COLUMN_DEC + 1;

    static final String BIT_SET = "●";
    static final String BIT_CLEAR = "·";

    private static final Set<Style> SET_STYLE = Set.of(Style.HIGHLIGHT);
    private static final Set<Style> CLEAR_STYLE = Set.of(Style.MUTED);
    private static final Set<Style> NUMBER_STYLE = Set.of(Style.MONOSPACE);

    private final MemoryContextImpl memory;

    public MemoryTableModel(MemoryContextImpl memory) {
        this.memory = Objects.requireNonNull(memory);
    }

    @Override
    public int getRowCount() {
        return MemoryContextImpl.LINES;
    }

    @Override
    public int getColumnCount() {
        return COLUMN_CHAR + 1;
    }

    @Override
    public String getColumnName(int column) {
        switch (column) {
            case COLUMN_LINE:
                return "Line";
            case COLUMN_HEX:
                return "Hex";
            case COLUMN_DEC:
                return "Dec";
            case COLUMN_CHAR:
                return "Char";
            default:
                int bit = column - COLUMN_FIRST_BIT;
                if (bit < 5) {
                    return "L";
                } else if (bit >= 13 && bit <= 15) {
                    return "I";
                }
                return "";
        }
    }

    @Override
    public int getColumnLength(int column) {
        switch (column) {
            case COLUMN_LINE:
                return 2;
            case COLUMN_HEX:
                return 10;
            case COLUMN_DEC:
                return 11;
            case COLUMN_CHAR:
                return 4;
            default:
                return 1;
        }
    }

    @Override
    public String getText(int row, int column) {
        int word = memory.peekWord(row);
        switch (column) {
            case COLUMN_LINE:
                return String.format("%02d", row);
            case COLUMN_HEX:
                return Numbers.formatHex(word, 32);
            case COLUMN_DEC:
                return Numbers.formatSigned(word, 32);
            case COLUMN_CHAR:
                return Numbers.formatChar(word >>> 24) + Numbers.formatChar(word >>> 16)
                        + Numbers.formatChar(word >>> 8) + Numbers.formatChar(word);
            default:
                return isSet(word, column) ? BIT_SET : BIT_CLEAR;
        }
    }

    @Override
    public Set<Style> getStyle(int row, int column) {
        switch (column) {
            case COLUMN_LINE:
                return CLEAR_STYLE;
            case COLUMN_HEX:
            case COLUMN_DEC:
            case COLUMN_CHAR:
                return NUMBER_STYLE;
            default:
                return isSet(memory.peekWord(row), column) ? SET_STYLE : CLEAR_STYLE;
        }
    }

    @Override
    public boolean isEditable(int row, int column) {
        return column == COLUMN_HEX || column == COLUMN_DEC || column == COLUMN_CHAR;
    }

    @Override
    public void setText(int row, int column, String text) {
        switch (column) {
            case COLUMN_HEX:
            case COLUMN_DEC:
                memory.writeWord(row, parseWord(text));
                break;
            case COLUMN_CHAR:
                memory.writeWord(row, charsToWord(text));
                break;
            default:
                throw new IllegalArgumentException("The cell cannot be edited");
        }
    }

    /**
     * Inverts a bit, if the column shows a bit.
     *
     * @param row    row
     * @param column column
     */
    public void toggleBit(int row, int column) {
        if (column >= COLUMN_FIRST_BIT && column < COLUMN_HEX) {
            int word = memory.peekWord(row);
            memory.writeWord(row, word ^ (1 << (column - COLUMN_FIRST_BIT)));
        }
    }

    private static boolean isSet(int word, int column) {
        return ((word >>> (column - COLUMN_FIRST_BIT)) & 1) != 0;
    }

    private static int parseWord(String text) {
        long value = Numbers.parseLong(text.trim());
        if (value < Integer.MIN_VALUE || value > 0xFFFFFFFFL) {
            throw new NumberFormatException("The number does not fit in 32 bits: " + text);
        }
        return (int) value;
    }

    private static int charsToWord(String text) {
        if (text.length() > 4) {
            throw new IllegalArgumentException("A line has at most 4 characters");
        }
        int word = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c > 0xFF) {
                throw new IllegalArgumentException("Not an 8-bit character: " + c);
            }
            word |= c << ((3 - i) * 8);
        }
        return word;
    }
}
