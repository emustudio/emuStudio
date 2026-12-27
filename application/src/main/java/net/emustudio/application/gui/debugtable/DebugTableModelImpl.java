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
package net.emustudio.application.gui.debugtable;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;

import javax.swing.event.TableModelEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Debugger table with columns address, instruction and opcode, filled by the decoder of the CPU.
 */
public class DebugTableModelImpl extends DebugTableModel {
    private static final String[] COLUMNS = {"Address", "Instruction", "Opcode"};
    private static final int COLUMN_ADDRESS = 0;
    private static final int COLUMN_INSTRUCTION = 1;

    private final CPUContext cpuContext;
    private final Decoder decoder;
    private final PaginatingDisassembler ida;
    private final int addressBits;

    /**
     * Creates an empty table for a computer without a CPU.
     */
    public DebugTableModelImpl() {
        this.cpuContext = null;
        this.decoder = null;
        this.ida = null;
        this.addressBits = 16;
    }

    public DebugTableModelImpl(CPU cpu, CPUContext cpuContext) {
        this.cpuContext = Objects.requireNonNull(cpuContext);
        this.decoder = Objects.requireNonNull(cpuContext.getDecoder());
        this.ida = new PaginatingDisassembler(new CallFlow(decoder), cpu::getAddressSpaceSize);
        this.addressBits = Math.max(1, 32 - Integer.numberOfLeadingZeros(Math.max(1, cpu.getAddressSpaceSize() - 1)));
    }

    @Override
    public void setMaxRows(int maxRows) {
        if (ida != null) {
            ida.setInstructionsPerPage(maxRows);
            fireTableChanged(new TableModelEvent(this));
        }
    }

    @Override
    public int getRowCount() {
        return (ida != null) ? ida.getInstructionsPerPage() : 0;
    }

    @Override
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int col) {
        return COLUMNS[col];
    }

    @Override
    public Class<?> getColumnClass(int columnIndex) {
        return String.class;
    }

    @Override
    public void previousPage() {
        Optional.ofNullable(ida).ifPresent(i -> {
            i.pagePrevious();
            fireTableDataChanged();
        });
    }

    @Override
    public void seekBackwardPage(final int value) {
        Optional.ofNullable(ida).ifPresent(i -> {
            for (int counter = 0; counter < value; counter++) {
                i.pagePrevious();
            }
            fireTableDataChanged();
        });
    }

    @Override
    public void firstPage() {
        Optional.ofNullable(ida).ifPresent(i -> {
            i.pageFirst();
            fireTableDataChanged();
        });
    }

    @Override
    public void nextPage() {
        Optional.ofNullable(ida).ifPresent(i -> {
            i.pageNext();
            fireTableDataChanged();
        });
    }

    @Override
    public void seekForwardPage(final int value) {
        Optional.ofNullable(ida).ifPresent(i -> {
            for (int counter = 0; counter < value; counter++) {
                i.pageNext();
            }
            fireTableDataChanged();
        });
    }

    @Override
    public void lastPage() {
        Optional.ofNullable(ida).ifPresent(i -> {
            i.pageLast();
            fireTableDataChanged();
        });
    }

    @Override
    public void currentPage() {
        Optional.ofNullable(ida).ifPresent(i -> {
            i.pageCurrent();
            fireTableDataChanged();
        });
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        if (ida == null) {
            return null;
        }
        int location = ida.rowToLocation(cpuContext.getInstructionLocation(), rowIndex);
        if (location == -1) {
            return null;
        }
        if (columnIndex == COLUMN_ADDRESS) {
            return Numbers.formatHex(location, addressBits);
        }
        try {
            DecodedInstruction instruction = decoder.decode(location);
            return (columnIndex == COLUMN_INSTRUCTION)
                    ? instruction.getText()
                    : Numbers.formatHexDigits(instruction.getOpcode());
        } catch (InvalidInstructionException e) {
            return (columnIndex == COLUMN_INSTRUCTION) ? "unknown" : "";
        } catch (IndexOutOfBoundsException e) {
            return "";
        }
    }

    @Override
    public boolean isCellEditable(int rowIndex, int columnIndex) {
        return false;
    }

    @Override
    public boolean isRowAtCurrentInstruction(int rowIndex) {
        return Optional.ofNullable(ida).map(i -> i.isRowAtCurrentInstruction(rowIndex)).orElse(false);
    }

    @Override
    public void memoryChanged(int from, int to) {
        Optional.ofNullable(ida).ifPresent(i -> i.flushCache(from, to + 1));
        fireTableDataChanged();
    }

    @Override
    public int guessPreviousInstructionLocation() {
        if (ida == null) {
            return 0;
        }
        int current = cpuContext.getInstructionLocation();
        int location = ida.rowToLocation(current, ida.getCurrentInstructionRow() - 1);
        if (location < 0) {
            return Math.max(0, current - 1);
        }
        return location;
    }
}
