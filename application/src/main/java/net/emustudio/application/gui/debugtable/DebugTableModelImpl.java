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

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.gui.AnnotationOwners;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;

import javax.swing.event.TableModelEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Debugger table filled by the decoder of the CPU. Next to the instruction, it shows labels and comments; if the CPU
 * supports breakpoints, the first column shows them and a click adds or removes a breakpoint of the user.
 */
public class DebugTableModelImpl extends DebugTableModel {
    private enum Column {
        BREAKPOINT("", Boolean.class),
        ADDRESS("Address", String.class),
        LABEL("Label", String.class),
        INSTRUCTION("Instruction", String.class),
        OPCODE("Opcode", String.class),
        COMMENT("Comment", String.class);

        final String title;
        final Class<?> type;

        Column(String title, Class<?> type) {
            this.title = title;
            this.type = type;
        }
    }

    private final List<Column> columns;
    private final CPUContext cpuContext;
    private final Decoder decoder;
    private final PaginatingDisassembler ida;
    private final int addressBits;
    private final AnnotationStore annotations;
    private final AnnotationOwners owners;

    /**
     * Creates an empty table for a computer without a CPU.
     */
    public DebugTableModelImpl() {
        this.columns = List.of(Column.ADDRESS, Column.INSTRUCTION, Column.OPCODE);
        this.cpuContext = null;
        this.decoder = null;
        this.ida = null;
        this.addressBits = 16;
        this.annotations = null;
        this.owners = null;
    }

    public DebugTableModelImpl(CPU cpu, CPUContext cpuContext, AnnotationStore annotations, AnnotationOwners owners) {
        this.columns = cpu.isBreakpointSupported()
                ? List.of(Column.values())
                : List.of(Column.ADDRESS, Column.LABEL, Column.INSTRUCTION, Column.OPCODE, Column.COMMENT);
        this.cpuContext = Objects.requireNonNull(cpuContext);
        this.decoder = Objects.requireNonNull(cpuContext.getDecoder());
        this.ida = new PaginatingDisassembler(new CallFlow(decoder), cpu::getAddressSpaceSize);
        this.addressBits = Math.max(1, 32 - Integer.numberOfLeadingZeros(Math.max(1, cpu.getAddressSpaceSize() - 1)));
        this.annotations = Objects.requireNonNull(annotations);
        this.owners = Objects.requireNonNull(owners);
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
        return columns.size();
    }

    @Override
    public String getColumnName(int col) {
        return columns.get(col).title;
    }

    @Override
    public Class<?> getColumnClass(int columnIndex) {
        return columns.get(columnIndex).type;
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
    public int getLocationAt(int rowIndex) {
        if (ida == null) {
            return -1;
        }
        return ida.rowToLocation(cpuContext.getInstructionLocation(), rowIndex);
    }

    @Override
    public String formatAddress(int location) {
        return Numbers.formatHex(location, addressBits);
    }

    @Override
    public int getCommentColumn() {
        return columns.indexOf(Column.COMMENT);
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        int location = getLocationAt(rowIndex);
        if (location < 0) {
            return null;
        }
        switch (columns.get(columnIndex)) {
            case BREAKPOINT:
                return annotations.contains(location, Annotations.Kind.BREAKPOINT);
            case ADDRESS:
                return formatAddress(location);
            case LABEL:
                return texts(location, Annotations.Kind.LABEL, ", ");
            case COMMENT:
                return texts(location, Annotations.Kind.COMMENT, "; ");
            default:
                return decode(location, columns.get(columnIndex));
        }
    }

    private String decode(int location, Column column) {
        try {
            DecodedInstruction instruction = decoder.decode(location);
            return (column == Column.INSTRUCTION)
                    ? instruction.getText()
                    : Numbers.formatHexDigits(instruction.getOpcode());
        } catch (InvalidInstructionException e) {
            return (column == Column.INSTRUCTION) ? "unknown" : "";
        } catch (IndexOutOfBoundsException e) {
            return "";
        }
    }

    private String texts(int location, Annotations.Kind kind, String separator) {
        return annotations.get(location, location + 1).stream()
                .filter(a -> a.getKind() == kind && !a.getText().isBlank())
                .map(Annotation::getText)
                .collect(Collectors.joining(separator));
    }

    @Override
    public void setValueAt(Object value, int rowIndex, int columnIndex) {
        int location = getLocationAt(rowIndex);
        if (columns.get(columnIndex) == Column.BREAKPOINT && location >= 0 && value instanceof Boolean) {
            annotations.setUserBreakpoint(location, (Boolean) value);
            fireTableCellUpdated(rowIndex, columnIndex);
        }
    }

    @Override
    public boolean isCellEditable(int rowIndex, int columnIndex) {
        return columns.get(columnIndex) == Column.BREAKPOINT && getLocationAt(rowIndex) >= 0;
    }

    @Override
    public String getToolTipAt(int rowIndex, int columnIndex) {
        int location = getLocationAt(rowIndex);
        if (location < 0) {
            return null;
        }
        switch (columns.get(columnIndex)) {
            case BREAKPOINT:
                return owners.describeBreakpoint(annotations.get(location, location + 1));
            case LABEL:
            case COMMENT:
                Object text = getValueAt(rowIndex, columnIndex);
                return "".equals(text) ? null : (String) text;
            default:
                return null;
        }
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
