/* SPDX-FileCopyrightText: 2016-2017 Michal Šipoš
   SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.rasp.gui;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.memory.rasp.Disassembly;
import net.emustudio.plugins.memory.rasp.MemoryContextImpl;
import net.emustudio.plugins.memory.rasp.api.RaspLabel;

import java.util.List;
import java.util.Objects;

/**
 * Cells of the memory: the address, the label, the value and the instruction which starts there. The value can be
 * edited.
 */
public class MemoryTableModel implements TableModel {
    public static final int COLUMN_ADDRESS = 0;
    public static final int COLUMN_LABEL = 1;
    public static final int COLUMN_VALUE = 2;
    public static final int COLUMN_INSTRUCTION = 3;

    private static final List<Column> COLUMNS = List.of(
            Column.of("Address").length(7).numeric(), Column.of("Label").length(12),
            Column.of("Value").length(11).numeric(), Column.of("Instruction")
    );

    private final MemoryContextImpl memory;
    private volatile boolean changed = true;
    private Disassembly disassembly; // UI thread only

    public MemoryTableModel(MemoryContextImpl memory) {
        this.memory = Objects.requireNonNull(memory);
    }

    /**
     * Tells the model that the memory has changed.
     */
    public void memoryChanged() {
        changed = true;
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
                return Cell.of(memory.getLabel(row).map(RaspLabel::getName).orElse("")).style(Style.BOLD);
            case COLUMN_VALUE:
                return Cell.of(String.valueOf(memory.peek(row))).style(Style.MONOSPACE).editable();
            default:
                Disassembly current = getDisassembly();
                return Cell.of((row < current.size()) ? current.getInstruction(row).orElse("") : "")
                        .style(Style.MONOSPACE, Style.MUTED);
        }
    }

    /**
     * Writes a value to the memory.
     *
     * @throws IllegalArgumentException if the text is not a number
     */
    public void edit(int row, int column, String text) {
        try {
            memory.write(row, Numbers.parseInt(text.trim()));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + text + "' is not a number", e);
        }
    }

    private Disassembly getDisassembly() {
        if (changed || disassembly == null) {
            changed = false;
            disassembly = memory.disassemble();
        }
        return disassembly;
    }
}
