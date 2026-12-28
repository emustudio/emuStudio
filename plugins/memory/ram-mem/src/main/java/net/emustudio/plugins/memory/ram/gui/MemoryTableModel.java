/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ram.gui;

import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.memory.ram.MemoryContextImpl;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamLabel;

import java.util.Objects;
import java.util.Set;

/**
 * Cells of the memory up to the last instruction: the address, the label and the instruction.
 */
public class MemoryTableModel implements TableModel {
    public static final int COLUMN_ADDRESS = 0;
    public static final int COLUMN_LABEL = 1;
    public static final int COLUMN_INSTRUCTION = 2;

    private static final Set<Style> ADDRESS_STYLE = Set.of(Style.MONOSPACE, Style.MUTED);
    private static final Set<Style> LABEL_STYLE = Set.of(Style.BOLD);
    private static final Set<Style> INSTRUCTION_STYLE = Set.of(Style.MONOSPACE);

    private final MemoryContextImpl memory;

    public MemoryTableModel(MemoryContextImpl memory) {
        this.memory = Objects.requireNonNull(memory);
    }

    @Override
    public int getRowCount() {
        return memory.getUsedSize();
    }

    @Override
    public int getColumnCount() {
        return 3;
    }

    @Override
    public String getColumnName(int column) {
        switch (column) {
            case COLUMN_ADDRESS:
                return "Address";
            case COLUMN_LABEL:
                return "Label";
            default:
                return "Instruction";
        }
    }

    @Override
    public int getColumnLength(int column) {
        switch (column) {
            case COLUMN_ADDRESS:
                return 7;
            case COLUMN_LABEL:
                return 12;
            default:
                return 0;
        }
    }

    @Override
    public boolean isNumeric(int column) {
        return column == COLUMN_ADDRESS;
    }

    @Override
    public String getText(int row, int column) {
        switch (column) {
            case COLUMN_ADDRESS:
                return String.valueOf(row);
            case COLUMN_LABEL:
                return memory.getLabel(row).map(RamLabel::getName).orElse("");
            default:
                RamInstruction instruction = memory.peek(row);
                return (instruction == null) ? "" : instruction.toString();
        }
    }

    @Override
    public Set<Style> getStyle(int row, int column) {
        switch (column) {
            case COLUMN_ADDRESS:
                return ADDRESS_STYLE;
            case COLUMN_LABEL:
                return LABEL_STYLE;
            default:
                return INSTRUCTION_STYLE;
        }
    }
}
