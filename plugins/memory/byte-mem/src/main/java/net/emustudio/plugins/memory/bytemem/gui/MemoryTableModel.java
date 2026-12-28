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
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Cells of one bank, as the CPU would see them if the bank was selected: 16 cells in a row, after the address of the
 * row. Cells show hexadecimal values or characters. ROM cells are muted and cannot be edited; found cells are
 * highlighted.
 */
@ThreadSafe
public class MemoryTableModel implements TableModel {
    public static final int CELLS_IN_ROW = 16;
    public static final int COLUMN_ADDRESS = 0;

    private static final Pattern HEX_DIGITS = Pattern.compile("[0-9a-fA-F]{1,2}");
    private static final Set<Style> ADDRESS_STYLE = Set.of(Style.MUTED);
    private static final Set<Style> CELL_STYLE = Set.of(Style.MONOSPACE);
    private static final Set<Style> ROM_STYLE = Set.of(Style.MONOSPACE, Style.MUTED);
    private static final Set<Style> FOUND_STYLE = Set.of(Style.MONOSPACE, Style.HIGHLIGHT);

    private final MemoryContextImpl memory;
    private volatile int bank;
    private volatile boolean ascii;
    private volatile long found = -1; // address << 32 | length

    public MemoryTableModel(MemoryContextImpl memory) {
        this.memory = Objects.requireNonNull(memory);
    }

    /**
     * Returns the address of a cell.
     *
     * @param row    row
     * @param column column of the cell (1 - 16)
     * @return address
     */
    public static int address(int row, int column) {
        return row * CELLS_IN_ROW + column - 1;
    }

    /**
     * @param address address
     * @return row of the address
     */
    public static int row(int address) {
        return address / CELLS_IN_ROW;
    }

    /**
     * @param address address
     * @return column of the address
     */
    public static int column(int address) {
        return address % CELLS_IN_ROW + 1;
    }

    /**
     * Parses the value of a cell. One or two digits are hexadecimal, as cells show them; other numbers are parsed by
     * {@link Numbers#parseInt(String)}, so {@code 65d} and {@code 0b1000001} work too. In the ASCII view, one character
     * is its code.
     *
     * @param text  text
     * @param ascii true in the ASCII view
     * @return value
     * @throws IllegalArgumentException if the text is not a value of a byte
     */
    public static byte parseValue(String text, boolean ascii) {
        if (ascii && text.length() == 1) {
            char character = text.charAt(0);
            if (character > 0xFF) {
                throw new IllegalArgumentException("Character " + character + " does not fit in a byte");
            }
            return (byte) character;
        }
        String trimmed = text.trim();
        if (!ascii && HEX_DIGITS.matcher(trimmed).matches()) {
            return (byte) Integer.parseInt(trimmed, 16);
        }
        int value;
        try {
            value = Numbers.parseInt(trimmed);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + text + "' is not a number, e.g. 3E, 0x3E or 62d");
        }
        if (value < Byte.MIN_VALUE || value > 0xFF) {
            throw new IllegalArgumentException("Value " + trimmed + " does not fit in a byte (-128 - 255)");
        }
        return (byte) value;
    }

    /**
     * @return shown bank
     */
    public int getBank() {
        return bank;
    }

    /**
     * Shows another bank.
     *
     * @param bank bank
     * @throws IndexOutOfBoundsException if the bank does not exist
     */
    public void setBank(int bank) {
        if (bank < 0 || bank >= memory.getBanksCount()) {
            throw new IndexOutOfBoundsException("Bank " + bank + " does not exist");
        }
        this.bank = bank;
    }

    /**
     * @return true if cells show characters
     */
    public boolean isAscii() {
        return ascii;
    }

    /**
     * Shows characters, or hexadecimal values.
     *
     * @param ascii true for characters
     */
    public void setAscii(boolean ascii) {
        this.ascii = ascii;
    }

    /**
     * Highlights found cells.
     *
     * @param address first cell
     * @param length  number of cells; 0 removes the highlight
     */
    public void setFound(int address, int length) {
        this.found = (length <= 0) ? -1 : ((long) address << 32) | length;
    }

    /**
     * Reads a cell of the shown bank.
     *
     * @param address address
     * @return value
     */
    public byte getValue(int address) {
        return memory.peekBank(bank, address);
    }

    @Override
    public int getRowCount() {
        return MemoryContextImpl.SIZE / CELLS_IN_ROW;
    }

    @Override
    public int getColumnCount() {
        return CELLS_IN_ROW + 1;
    }

    @Override
    public String getColumnName(int column) {
        return (column == COLUMN_ADDRESS) ? "Address" : Numbers.formatHexDigits(column - 1, 4);
    }

    @Override
    public int getColumnLength(int column) {
        return (column == COLUMN_ADDRESS) ? 6 : 2;
    }

    @Override
    public String getText(int row, int column) {
        if (column == COLUMN_ADDRESS) {
            return Numbers.formatHex(row * CELLS_IN_ROW, 16);
        }
        byte value = getValue(address(row, column));
        return ascii ? Numbers.formatChar(value) : Numbers.formatHexDigits(value, 8);
    }

    @Override
    public Set<Style> getStyle(int row, int column) {
        if (column == COLUMN_ADDRESS) {
            return ADDRESS_STYLE;
        }
        int address = address(row, column);
        long found = this.found;
        if (found >= 0 && address >= (found >>> 32) && address < (found >>> 32) + (int) found) {
            return FOUND_STYLE;
        }
        return memory.isReadOnly(address) ? ROM_STYLE : CELL_STYLE;
    }

    @Override
    public boolean isEditable(int row, int column) {
        return column != COLUMN_ADDRESS && !memory.isReadOnly(address(row, column));
    }

    @Override
    public void setText(int row, int column, String text) {
        if (!isEditable(row, column)) {
            throw new IllegalArgumentException("The cell is read-only");
        }
        memory.writeBank(bank, address(row, column), parseValue(text, ascii));
    }
}
