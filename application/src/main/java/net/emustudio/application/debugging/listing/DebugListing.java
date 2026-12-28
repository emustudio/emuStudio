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
package net.emustudio.application.debugging.listing;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.Evaluation;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.jcip.annotations.NotThreadSafe;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Rows and columns of the debugger, for any UI. Rows are instructions decoded by the CPU, in pages around the current
 * instruction. Columns are expressions evaluated at the address of each row; if the CPU supports breakpoints, the first
 * column shows them.
 * <p>
 * Use it from one thread at a time.
 */
@NotThreadSafe
public final class DebugListing {
    private final List<DebuggingImpl.Column> columns;
    private final int firstExpressionColumn;
    private final int commentColumn;
    private final CPUContext cpuContext;
    private final PaginatingDisassembler ida;
    private final int addressBits;
    private final AnnotationStore annotations;
    private final AnnotationOwners owners;

    /**
     * Creates an empty listing for a computer without a CPU.
     *
     * @param columns columns of the debugger
     */
    public DebugListing(List<DebuggingImpl.Column> columns) {
        this.columns = List.copyOf(columns);
        this.firstExpressionColumn = 0;
        this.commentColumn = findCommentColumn(this.columns, 0);
        this.cpuContext = null;
        this.ida = null;
        this.addressBits = 16;
        this.annotations = null;
        this.owners = null;
    }

    public DebugListing(CPU cpu, CPUContext cpuContext, List<DebuggingImpl.Column> columns,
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

    /**
     * @return true if there is a CPU, so rows show its instructions
     */
    public boolean hasCpu() {
        return ida != null;
    }

    /**
     * @return true if the first column shows breakpoints
     */
    public boolean isBreakpointSupported() {
        return firstExpressionColumn > 0;
    }

    public boolean isBreakpointColumn(int column) {
        return column < firstExpressionColumn;
    }

    private DebuggingImpl.Column expressionColumn(int column) {
        return columns.get(column - firstExpressionColumn);
    }

    public void setMaxRows(int maxRows) {
        if (ida != null) {
            ida.setInstructionsPerPage(maxRows);
        }
    }

    public int getRowCount() {
        return (ida != null) ? ida.getInstructionsPerPage() : 0;
    }

    public int getColumnCount() {
        return firstExpressionColumn + columns.size();
    }

    /**
     * @return title of the column; empty for the column of breakpoints
     */
    public String getColumnName(int column) {
        return isBreakpointColumn(column) ? "" : expressionColumn(column).getTitle();
    }

    /**
     * @return index of the column with comments, or -1 if there is none
     */
    public int getCommentColumn() {
        return commentColumn;
    }

    /**
     * @param row row
     * @return address of the instruction in the row, or -1 if the row is empty
     */
    public int getLocationAt(int row) {
        if (ida == null) {
            return -1;
        }
        return ida.rowToLocation(cpuContext.getInstructionLocation(), row);
    }

    /**
     * @return address as the debugger shows it
     */
    public String formatAddress(int location) {
        return Numbers.formatHex(location, addressBits);
    }

    /**
     * @return {@link Boolean} for the column of breakpoints, otherwise {@link Evaluation}; null for an empty row
     */
    public Object getValueAt(int row, int column) {
        int location = getLocationAt(row);
        if (location < 0) {
            return null;
        }
        if (isBreakpointColumn(column)) {
            return annotations.contains(location, Annotations.Kind.BREAKPOINT);
        }
        return expressionColumn(column).getExpression().evaluateAt(location);
    }

    /**
     * Adds or removes a breakpoint of the user at the instruction in a row.
     *
     * @return false if the CPU does not support breakpoints or the row is empty
     */
    public boolean setBreakpoint(int row, boolean present) {
        int location = getLocationAt(row);
        if (!isBreakpointSupported() || location < 0) {
            return false;
        }
        annotations.setUserBreakpoint(location, present);
        return true;
    }

    public boolean isCellEditable(int row, int column) {
        return isBreakpointColumn(column) && getLocationAt(row) >= 0;
    }

    /**
     * @return tool tip of a cell, or null
     */
    public String getToolTipAt(int row, int column) {
        int location = getLocationAt(row);
        if (location < 0) {
            return null;
        }
        if (isBreakpointColumn(column)) {
            return owners.describeBreakpoint(annotations.get(location, location + 1));
        }
        String text = expressionColumn(column).getExpression().evaluateAt(location).getText();
        return text.isEmpty() ? null : text;
    }

    public boolean isRowAtCurrentInstruction(int row) {
        return ida != null && ida.isRowAtCurrentInstruction(row);
    }

    public void previousPage() {
        if (ida != null) {
            ida.pagePrevious();
        }
    }

    public void seekBackwardPage(int pages) {
        if (ida != null) {
            for (int counter = 0; counter < pages; counter++) {
                ida.pagePrevious();
            }
        }
    }

    public void firstPage() {
        if (ida != null) {
            ida.pageFirst();
        }
    }

    public void nextPage() {
        if (ida != null) {
            ida.pageNext();
        }
    }

    public void seekForwardPage(int pages) {
        if (ida != null) {
            for (int counter = 0; counter < pages; counter++) {
                ida.pageNext();
            }
        }
    }

    public void lastPage() {
        if (ida != null) {
            ida.pageLast();
        }
    }

    /**
     * Shows the page with the current instruction.
     */
    public void currentPage() {
        if (ida != null) {
            ida.pageCurrent();
        }
    }

    /**
     * Forgets decoded instructions in a range of memory.
     *
     * @param from first changed address
     * @param to   last changed address
     */
    public void memoryChanged(int from, int to) {
        if (ida != null) {
            ida.flushCache(from, to + 1);
        }
    }

    /**
     * @return address of the instruction before the current one, as far as it can be guessed
     */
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
