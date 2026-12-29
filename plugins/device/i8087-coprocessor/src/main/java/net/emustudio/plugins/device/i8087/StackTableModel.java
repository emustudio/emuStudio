/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;

import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The register stack from its top. Each value is shown as a decimal number and as it is stored.
 */
final class StackTableModel implements TableModel {
    static final int COLUMN_REGISTER = 0;
    static final int COLUMN_VALUE = 1;
    static final int COLUMN_STORED = 2;
    static final int COLUMN_TAG = 3;

    private static final int REGISTERS = 8;
    private static final int TAG_EMPTY = 3;
    private static final String[] TAGS = {"Valid", "Zero", "Special", "Empty"};
    private static final String[] COLUMNS = {"Register", "Value", "Hexadecimal", "Tag"};
    private static final int[] COLUMN_LENGTHS = {8, 27, 23, 0}; // the last one takes the rest of the width

    private final Supplier<NumericCoprocessor.Snapshot> snapshot;

    StackTableModel(Supplier<NumericCoprocessor.Snapshot> snapshot) {
        this.snapshot = Objects.requireNonNull(snapshot);
    }

    @Override
    public int getRowCount() {
        return REGISTERS;
    }

    @Override
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMNS[column];
    }

    @Override
    public int getColumnLength(int column) {
        return COLUMN_LENGTHS[column];
    }

    @Override
    public String getText(int row, int column) {
        NumericCoprocessor.Snapshot current = snapshot.get();
        boolean empty = current.tag(row) == TAG_EMPTY;
        ExtendedReal value = current.register(row);
        switch (column) {
            case COLUMN_REGISTER:
                return "ST(" + row + ")";
            case COLUMN_VALUE:
                return empty ? "" : value.format();
            case COLUMN_STORED:
                return empty ? "" : String.format("%04X %016X", value.signExponent, value.significand);
            case COLUMN_TAG:
                return TAGS[current.tag(row)];
            default:
                throw new IllegalArgumentException("No column " + column);
        }
    }

    @Override
    public String getTooltip(int row, int column) {
        return column == COLUMN_REGISTER ? "Physical register " + ((snapshot.get().top + row) & 7) : "";
    }

    @Override
    public Set<Style> getStyle(int row, int column) {
        if (snapshot.get().tag(row) == TAG_EMPTY) {
            return Set.of(Style.MUTED);
        }
        return column == COLUMN_VALUE || column == COLUMN_STORED ? Set.of(Style.MONOSPACE) : Set.of();
    }
}
