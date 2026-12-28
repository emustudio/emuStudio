/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2016-2017  Michal Šipoš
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
package net.emustudio.plugins.memory.rasp.gui;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.memory.rasp.Disassembly;
import net.emustudio.plugins.memory.rasp.MemoryContextImpl;
import net.emustudio.plugins.memory.rasp.api.RaspLabel;

import java.util.Objects;
import java.util.Set;

/**
 * Cells of the memory: the address, the label, the value and the instruction which starts there. The value can be
 * edited.
 */
public class MemoryTableModel implements TableModel {
    public static final int COLUMN_ADDRESS = 0;
    public static final int COLUMN_LABEL = 1;
    public static final int COLUMN_VALUE = 2;
    public static final int COLUMN_INSTRUCTION = 3;

    private static final Set<Style> ADDRESS_STYLE = Set.of(Style.MONOSPACE, Style.MUTED);
    private static final Set<Style> LABEL_STYLE = Set.of(Style.BOLD);
    private static final Set<Style> VALUE_STYLE = Set.of(Style.MONOSPACE);
    private static final Set<Style> INSTRUCTION_STYLE = Set.of(Style.MONOSPACE, Style.MUTED);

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
    public int getColumnCount() {
        return 4;
    }

    @Override
    public String getColumnName(int column) {
        switch (column) {
            case COLUMN_ADDRESS:
                return "Address";
            case COLUMN_LABEL:
                return "Label";
            case COLUMN_VALUE:
                return "Value";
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
            case COLUMN_VALUE:
                return 11;
            default:
                return 0;
        }
    }

    @Override
    public String getText(int row, int column) {
        switch (column) {
            case COLUMN_ADDRESS:
                return String.valueOf(row);
            case COLUMN_LABEL:
                return memory.getLabel(row).map(RaspLabel::getName).orElse("");
            case COLUMN_VALUE:
                return String.valueOf(memory.peek(row));
            default:
                Disassembly current = getDisassembly();
                return (row < current.size()) ? current.getInstruction(row).orElse("") : "";
        }
    }

    @Override
    public Set<Style> getStyle(int row, int column) {
        switch (column) {
            case COLUMN_ADDRESS:
                return ADDRESS_STYLE;
            case COLUMN_LABEL:
                return LABEL_STYLE;
            case COLUMN_VALUE:
                return VALUE_STYLE;
            default:
                return INSTRUCTION_STYLE;
        }
    }

    @Override
    public boolean isEditable(int row, int column) {
        return column == COLUMN_VALUE;
    }

    @Override
    public void setText(int row, int column, String text) {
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
