/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ram.gui;

import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.memory.ram.MemoryContextImpl;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamLabel;

import java.util.List;
import java.util.Objects;

/**
 * Cells of the memory up to the last instruction: the address, the label and the instruction.
 */
public class MemoryTableModel implements TableModel {
    public static final int COLUMN_ADDRESS = 0;
    public static final int COLUMN_LABEL = 1;
    public static final int COLUMN_INSTRUCTION = 2;

    private static final List<Column> COLUMNS = List.of(
            Column.of("Address").length(7).numeric(), Column.of("Label").length(12), Column.of("Instruction")
    );

    private final MemoryContextImpl memory;

    public MemoryTableModel(MemoryContextImpl memory) {
        this.memory = Objects.requireNonNull(memory);
    }

    @Override
    public int getRowCount() {
        return memory.getUsedSize();
    }

    @Override
    public List<Column> getColumns() {
        return COLUMNS;
    }

    @Override
    public Cell getCell(int row, int column) {
        switch (column) {
            case COLUMN_ADDRESS:
                return Cell.of(String.valueOf(row)).style(Style.MONOSPACE, Style.MUTED);
            case COLUMN_LABEL:
                return Cell.of(memory.getLabel(row).map(RamLabel::getName).orElse("")).style(Style.BOLD);
            default:
                RamInstruction instruction = memory.peek(row);
                return Cell.of((instruction == null) ? "" : instruction.toString()).style(Style.MONOSPACE);
        }
    }
}
