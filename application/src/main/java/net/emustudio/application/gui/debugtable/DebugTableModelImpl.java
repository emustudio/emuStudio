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
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.Evaluation;
import net.emustudio.application.gui.AnnotationOwners;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;

import javax.swing.event.TableModelEvent;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Debugger table filled by the decoder of the CPU. Columns are expressions evaluated at the address of each row; if the
 * CPU supports breakpoints, the first column shows them and a click adds or removes a breakpoint of the user.
 */
public class DebugTableModelImpl extends DebugTableModel {
    private final List<DebuggingImpl.Column> columns;
    private final int firstExpressionColumn;
    private final int commentColumn;
    private final CPUContext cpuContext;
    private final PaginatingDisassembler ida;
    private final int addressBits;
    private final AnnotationStore annotations;
    private final AnnotationOwners owners;

    /**
     * Creates an empty table for a computer without a CPU.
     *
     * @param columns columns of the debugger
     */
    public DebugTableModelImpl(List<DebuggingImpl.Column> columns) {
        this.columns = List.copyOf(columns);
        this.firstExpressionColumn = 0;
        this.commentColumn = findCommentColumn(this.columns, 0);
        this.cpuContext = null;
        this.ida = null;
        this.addressBits = 16;
        this.annotations = null;
        this.owners = null;
    }

    public DebugTableModelImpl(CPU cpu, CPUContext cpuContext, List<DebuggingImpl.Column> columns,
                               AnnotationStore annotations, AnnotationOwners owners) {
        this.columns = List.copyOf(columns);
        this.firstExpressionColumn = cpu.isBreakpointSupported() ? 1 : 0;
        this.commentColumn = findCommentColumn(this.columns, firstExpressionColumn);
        this.cpuContext = Objects.requireNonNull(cpuContext);
        this.ida = new PaginatingDisassembler(
                new CallFlow(Objects.requireNonNull(cpuContext.getDecoder())), cpu::getAddressSpaceSize
        );
        this.addressBits = Math.max(1, 32 - Integer.numberOfLeadingZeros(Math.max(1, cpu.getAddressSpaceSize() - 1)));
        this.annotations = Objects.requireNonNull(annotations);
        this.owners = Objects.requireNonNull(owners);
    }

    /**
     * @return index of the first column which shows just the comments, or -1
     */
    private static int findCommentColumn(List<DebuggingImpl.Column> columns, int offset) {
        for (int i = 0; i < columns.size(); i++) {
            String source = columns.get(i).getExpression().getSource().replaceAll("\\s", "").toLowerCase(Locale.ROOT);
            if (source.equals("comment()") || source.equals("comment")) {
                return offset + i;
            }
        }
        return -1;
    }

    private boolean isBreakpointColumn(int columnIndex) {
        return columnIndex < firstExpressionColumn;
    }

    private DebuggingImpl.Column expressionColumn(int columnIndex) {
        return columns.get(columnIndex - firstExpressionColumn);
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
        return firstExpressionColumn + columns.size();
    }

    @Override
    public String getColumnName(int col) {
        return isBreakpointColumn(col) ? "" : expressionColumn(col).getTitle();
    }

    @Override
    public Class<?> getColumnClass(int columnIndex) {
        return isBreakpointColumn(columnIndex) ? Boolean.class : Evaluation.class;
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
        return commentColumn;
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        int location = getLocationAt(rowIndex);
        if (location < 0) {
            return null;
        }
        if (isBreakpointColumn(columnIndex)) {
            return annotations.contains(location, Annotations.Kind.BREAKPOINT);
        }
        return expressionColumn(columnIndex).getExpression().evaluateAt(location);
    }

    @Override
    public void setValueAt(Object value, int rowIndex, int columnIndex) {
        int location = getLocationAt(rowIndex);
        if (isBreakpointColumn(columnIndex) && location >= 0 && value instanceof Boolean) {
            annotations.setUserBreakpoint(location, (Boolean) value);
            fireTableCellUpdated(rowIndex, columnIndex);
        }
    }

    @Override
    public boolean isCellEditable(int rowIndex, int columnIndex) {
        return isBreakpointColumn(columnIndex) && getLocationAt(rowIndex) >= 0;
    }

    @Override
    public String getToolTipAt(int rowIndex, int columnIndex) {
        int location = getLocationAt(rowIndex);
        if (location < 0) {
            return null;
        }
        if (isBreakpointColumn(columnIndex)) {
            return owners.describeBreakpoint(annotations.get(location, location + 1));
        }
        String text = expressionColumn(columnIndex).getExpression().evaluateAt(location).getText();
        return text.isEmpty() ? null : text;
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
