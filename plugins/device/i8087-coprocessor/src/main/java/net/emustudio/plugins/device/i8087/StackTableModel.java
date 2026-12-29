/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;

import java.util.List;
import java.util.Objects;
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
    private static final List<Column> COLUMNS = List.of(
            Column.of("Register").length(8), Column.of("Value").length(27), Column.of("Hexadecimal").length(23),
            Column.of("Tag")
    );

    private final Supplier<NumericCoprocessor.Snapshot> snapshot;

    StackTableModel(Supplier<NumericCoprocessor.Snapshot> snapshot) {
        this.snapshot = Objects.requireNonNull(snapshot);
    }

    @Override
    public int getRowCount() {
        return REGISTERS;
    }

    @Override
    public List<Column> getColumns() {
        return COLUMNS;
    }

    @Override
    public Cell getCell(int row, int column) {
        NumericCoprocessor.Snapshot current = snapshot.get();
        boolean empty = current.tag(row) == TAG_EMPTY;
        ExtendedReal value = current.register(row);
        Cell cell;
        switch (column) {
            case COLUMN_REGISTER:
                cell = Cell.of("ST(" + row + ")").tooltip("Physical register " + ((current.top + row) & 7));
                break;
            case COLUMN_VALUE:
                cell = Cell.of(empty ? "" : value.format()).style(Style.MONOSPACE);
                break;
            case COLUMN_STORED:
                cell = Cell.of(empty ? "" : String.format("%04X %016X", value.signExponent, value.significand))
                        .style(Style.MONOSPACE);
                break;
            case COLUMN_TAG:
                cell = Cell.of(TAGS[current.tag(row)]);
                break;
            default:
                throw new IllegalArgumentException("No column " + column);
        }
        return empty ? cell.style(Style.MUTED) : cell;
    }
}
