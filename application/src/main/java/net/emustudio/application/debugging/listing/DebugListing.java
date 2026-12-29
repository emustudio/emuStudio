/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.listing;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.Evaluation;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.jcip.annotations.NotThreadSafe;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntUnaryOperator;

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
    private final FoldingPager folding; // null if it is not supported
    private final int addressBits;
    private final AnnotationStore annotations;
    private final AnnotationOwners owners;
    private Pager pager; // one of the pagers above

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
        this.folding = null;
        this.addressBits = 16;
        this.annotations = null;
        this.owners = null;
    }

    /**
     * @param memory memory with instructions, or null; without it, repeated instructions cannot be folded
     */
    public DebugListing(CPU cpu, CPUContext cpuContext, MemoryContext<?> memory, List<DebuggingImpl.Column> columns,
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
        this.folding = (memory == null) ? null : new FoldingPager(
                cpuContext.getDecoder(), memory::peek, cpu::getAddressSpaceSize, cpuContext::getInstructionLocation,
                annotations
        );
        this.pager = ida;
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
        if (folding != null) {
            folding.setInstructionsPerPage(maxRows);
        }
    }

    public int getRowCount() {
        return (ida != null) ? pager.getInstructionsPerPage() : 0;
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
        return pager.rowToLocation(cpuContext.getInstructionLocation(), row);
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
        return ida != null && pager.isRowAtCurrentInstruction(row);
    }

    public void previousPage() {
        if (ida != null) {
            pager.pagePrevious();
        }
    }

    public void seekBackwardPage(int pages) {
        if (ida != null) {
            for (int counter = 0; counter < pages; counter++) {
                pager.pagePrevious();
            }
        }
    }

    public void firstPage() {
        if (ida != null) {
            pager.pageFirst();
        }
    }

    public void nextPage() {
        if (ida != null) {
            pager.pageNext();
        }
    }

    public void seekForwardPage(int pages) {
        if (ida != null) {
            for (int counter = 0; counter < pages; counter++) {
                pager.pageNext();
            }
        }
    }

    public void lastPage() {
        if (ida != null) {
            pager.pageLast();
        }
    }

    /**
     * Shows the page with the current instruction.
     */
    public void currentPage() {
        if (ida != null) {
            pager.pageCurrent();
        }
    }

    /**
     * Shows the page with an instruction in the middle, without moving the current instruction.
     *
     * @param location address of the instruction; nothing happens if it is not in the memory
     */
    public void showLocation(int location) {
        if (ida != null) {
            pager.pageAt(cpuContext.getInstructionLocation(), location);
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
        refresh();
    }

    /**
     * Searches and folds instructions again, because the memory or annotations could change. Any thread can call it.
     */
    public void refresh() {
        if (ida != null) {
            ida.refresh();
        }
        if (folding != null) {
            folding.refresh();
        }
    }

    public boolean isFoldingSupported() {
        return folding != null;
    }

    private boolean isFolding() {
        return folding != null && pager == folding;
    }

    /**
     * Shows adjacent identical instructions in one row, or each in its own row. The middle row keeps its instruction.
     */
    public void setFolding(boolean fold) {
        if (!isFoldingSupported() || fold == isFolding()) {
            return;
        }
        int current = cpuContext.getInstructionLocation();
        if (fold) {
            folding.collapseAll();
            folding.pageAt(current, ida.rowToLocation(current, ida.getCurrentInstructionRow()));
            ida.pageCurrent();
            pager = folding;
        } else {
            int location = folding.getShownLocation();
            if (location >= 0) {
                ida.pageAt(current, location);
            }
            pager = ida;
        }
    }

    /**
     * @return number of identical instructions in the row; 0 if the row is empty
     */
    public int getRepeats(int row) {
        if (isFolding()) {
            return folding.getRepeats(row);
        }
        return getLocationAt(row) < 0 ? 0 : 1;
    }

    /**
     * @return true if the row shows the first one of repeated instructions which the user expanded
     */
    public boolean isExpanded(int row) {
        return isFolding() && folding.isExpanded(row);
    }

    /**
     * @return true if the row shows any of repeated instructions which the user expanded
     */
    public boolean isInExpanded(int row) {
        return isFolding() && folding.isInExpanded(row);
    }

    /**
     * Expands repeated instructions in the row to more rows, or collapses them back. Nothing happens if there are none.
     */
    public void toggleRepeats(int row) {
        if (isFolding()) {
            folding.toggle(row);
        }
    }

    /**
     * @return true if the row shows the instruction at the address, even if it is folded there
     */
    public boolean isShownAt(int row, int location) {
        return location >= 0 && (isFolding() ? folding.findRow(location) == row : getLocationAt(row) == location);
    }

    /**
     * @return function which finds the row with the instruction at an address, or returns -1. It is valid only until the
     * page changes.
     */
    public IntUnaryOperator createRowFinder() {
        if (isFolding()) {
            return folding::findRow;
        }
        Map<Integer, Integer> rows = new HashMap<>();
        for (int row = 0; row < getRowCount(); row++) {
            int location = getLocationAt(row);
            if (location >= 0) {
                rows.put(location, row);
            }
        }
        return location -> rows.getOrDefault(location, -1);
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
