/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ssem.gui;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.memory.ssem.MemoryContextImpl;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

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

    private static final List<Column> COLUMNS = columns();

    private final MemoryContextImpl memory;

    public MemoryTableModel(MemoryContextImpl memory) {
        this.memory = Objects.requireNonNull(memory);
    }

    @Override
    public int getRowCount() {
        return MemoryContextImpl.LINES;
    }

    @Override
    public List<Column> getColumns() {
        return COLUMNS;
    }

    @Override
    public Cell getCell(int row, int column) {
        int word = memory.peekWord(row);
        switch (column) {
            case COLUMN_LINE:
                return Cell.of(String.format("%02d", row)).style(Style.MUTED);
            case COLUMN_HEX:
                return number(Numbers.formatHex(word, 32));
            case COLUMN_DEC:
                return number(Numbers.formatSigned(word, 32));
            case COLUMN_CHAR:
                return number(Numbers.formatChar(word >>> 24) + Numbers.formatChar(word >>> 16)
                        + Numbers.formatChar(word >>> 8) + Numbers.formatChar(word));
            default:
                return isSet(word, column)
                        ? Cell.of(BIT_SET).style(Style.HIGHLIGHT) : Cell.of(BIT_CLEAR).style(Style.MUTED);
        }
    }

    /**
     * Writes a word to the memory.
     *
     * @throws IllegalArgumentException if the text is not valid
     */
    public void edit(int row, int column, String text) {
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

    private static Cell number(String text) {
        return Cell.of(text).style(Style.MONOSPACE).editable();
    }

    private static List<Column> columns() {
        List<Column> columns = new ArrayList<>();
        columns.add(Column.of("Line").length(2));
        for (int bit = 0; bit < 32; bit++) {
            String name = (bit < 5) ? "L" : (bit >= 13 && bit <= 15) ? "I" : "";
            columns.add(Column.of(name).length(1));
        }
        columns.add(Column.of("Hex").length(10));
        columns.add(Column.of("Dec").length(11).numeric());
        columns.add(Column.of("Char").length(4));
        return List.copyOf(columns);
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
