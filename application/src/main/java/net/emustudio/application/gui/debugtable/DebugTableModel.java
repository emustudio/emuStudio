/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import net.emustudio.application.annotations.AnnotationColors;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.Evaluation;
import net.emustudio.application.debugging.flow.Jump;
import net.emustudio.application.debugging.listing.DebugListing;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;

import javax.swing.event.TableModelEvent;
import javax.swing.table.AbstractTableModel;
import java.awt.Color;
import java.util.List;
import java.util.function.IntUnaryOperator;
import java.util.stream.Collectors;

/**
 * Debugger table filled by the decoder of the CPU. Columns are expressions evaluated at the address of each row; if the
 * CPU supports breakpoints, the first column shows them and a click adds or removes a breakpoint of the user. The last
 * column is for arrows of jumps.
 *
 * @see DebugListing
 */
public class DebugTableModel extends AbstractTableModel {
    private final DebugListing listing;
    private final AnnotationStore annotations; // null if there is no CPU

    /**
     * Creates an empty table for a computer without a CPU.
     *
     * @param columns columns of the debugger
     */
    public DebugTableModel(List<DebuggingImpl.Column> columns) {
        this.listing = new DebugListing(columns);
        this.annotations = null;
    }

    /**
     * @param memory memory with instructions, or null; without it, repeated instructions cannot be folded
     */
    public DebugTableModel(CPU cpu, CPUContext cpuContext, MemoryContext<?> memory, List<DebuggingImpl.Column> columns,
                           AnnotationStore annotations, AnnotationOwners owners) {
        this.listing = new DebugListing(cpu, cpuContext, memory, columns, annotations, owners);
        this.annotations = annotations;
    }

    public void setMaxRows(int maxRows) {
        if (listing.hasCpu()) {
            listing.setMaxRows(maxRows);
            fireTableChanged(new TableModelEvent(this));
        }
    }

    public void firstPage() {
        turnPage(listing::firstPage);
    }

    public void previousPage() {
        turnPage(listing::previousPage);
    }

    public void currentPage() {
        turnPage(listing::currentPage);
    }

    public void nextPage() {
        turnPage(listing::nextPage);
    }

    public void seekBackwardPage(int pages) {
        turnPage(() -> listing.seekBackwardPage(pages));
    }

    public void seekForwardPage(int pages) {
        turnPage(() -> listing.seekForwardPage(pages));
    }

    /**
     * Shows the page with an instruction in the middle, without moving the current instruction.
     *
     * @param location address of the instruction
     */
    public void showLocation(int location) {
        turnPage(() -> listing.showLocation(location));
    }

    public boolean isFoldingSupported() {
        return listing.isFoldingSupported();
    }

    /**
     * Shows adjacent identical instructions in one row, or each in its own row.
     */
    public void setFolding(boolean fold) {
        turnPage(() -> listing.setFolding(fold));
    }

    /**
     * Expands repeated instructions in the row to more rows, or collapses them back. Nothing happens if there are none.
     */
    void toggleRepeats(int row) {
        turnPage(() -> listing.toggleRepeats(row));
    }

    /**
     * @return number of identical instructions in the row; 0 if the row is empty
     */
    int getRepeats(int row) {
        return listing.getRepeats(row);
    }

    boolean isFolded(int row) {
        return listing.getRepeats(row) > 1;
    }

    /**
     * @return true if the row shows the first one of repeated instructions which the user expanded
     */
    boolean isExpanded(int row) {
        return listing.isExpanded(row);
    }

    /**
     * @return true if the row shows any of repeated instructions which the user expanded
     */
    boolean isInExpanded(int row) {
        return listing.isInExpanded(row);
    }

    /**
     * @return true if the row shows the instruction at the address, even if it is folded there
     */
    boolean isShownAt(int row, int location) {
        return listing.isShownAt(row, location);
    }

    /**
     * @return function which finds the row with the instruction at an address, or returns -1
     */
    IntUnaryOperator createRowFinder() {
        return listing.createRowFinder();
    }

    /**
     * Reads the memory and annotations again when the table is painted.
     */
    public void refresh() {
        listing.refresh();
    }

    private void turnPage(Runnable action) {
        if (listing.hasCpu()) {
            action.run();
            fireTableDataChanged();
        }
    }

    @Override
    public int getRowCount() {
        return listing.getRowCount();
    }

    @Override
    public int getColumnCount() {
        return listing.getColumnCount() + (listing.hasCpu() ? 1 : 0);
    }

    @Override
    public String getColumnName(int column) {
        return isFlowColumn(column) ? "Flow" : listing.getColumnName(column);
    }

    @Override
    public Class<?> getColumnClass(int column) {
        if (isFlowColumn(column)) {
            return Jump.class;
        }
        return listing.isBreakpointColumn(column) ? Boolean.class : Evaluation.class;
    }

    /**
     * @return index of the column with arrows of jumps, or -1 if there is no CPU. It has no values, because the arrows
     * span more rows.
     */
    public int getFlowColumn() {
        return listing.hasCpu() ? listing.getColumnCount() : -1;
    }

    private boolean isFlowColumn(int column) {
        return column == getFlowColumn();
    }

    /**
     * @return index of the column which marks the current instruction: the one with addresses, or the first one with a text
     * if a plugin removed it; -1 if there is none
     */
    public int getMarkerColumn() {
        int first = -1;
        for (int i = listing.getColumnCount() - 1; i >= 0 && !listing.isBreakpointColumn(i); i--) {
            if (listing.getColumnName(i).equals("Address")) {
                return i;
            }
            first = i;
        }
        return first;
    }

    /**
     * @return true if the column has the text of the instruction, where the number of repeats belongs
     */
    boolean isInstructionText(int column) {
        return isInstructionColumn(column) && listing.getColumnName(column).equals("Instruction");
    }

    /**
     * @return true if the column shows the instruction, so it is not for breakpoints, jumps or comments
     */
    public boolean isInstructionColumn(int column) {
        return !listing.isBreakpointColumn(column) && !isFlowColumn(column) && column != getCommentColumn();
    }

    /**
     * @param row row
     * @return address of the instruction in the row, or -1 if the row is empty
     */
    public int getLocationAt(int row) {
        return listing.getLocationAt(row);
    }

    /**
     * @return address as the debugger shows it
     */
    public String formatAddress(int location) {
        return listing.formatAddress(location);
    }

    /**
     * @return index of the column with comments, or -1 if there is none
     */
    public int getCommentColumn() {
        return listing.getCommentColumn();
    }

    @Override
    public Object getValueAt(int row, int column) {
        return isFlowColumn(column) ? null : listing.getValueAt(row, column);
    }

    @Override
    public void setValueAt(Object value, int row, int column) {
        if (listing.isBreakpointColumn(column) && value instanceof Boolean
                && listing.setBreakpoint(row, (Boolean) value)) {
            fireTableCellUpdated(row, column);
        }
    }

    @Override
    public boolean isCellEditable(int row, int column) {
        return listing.isCellEditable(row, column);
    }

    /**
     * @return tool tip of a cell, or null
     */
    public String getToolTipAt(int row, int column) {
        return isFlowColumn(column) ? null : listing.getToolTipAt(row, column);
    }

    /**
     * @return true if the CPU stops before the instruction in the row
     */
    public boolean hasBreakpoint(int row) {
        return listing.isBreakpointSupported() && Boolean.TRUE.equals(getValueAt(row, 0));
    }

    /**
     * @return colors of all comments of the user which contain the address in the row
     */
    List<Color> getAnnotationColors(int row) {
        int location = getLocationAt(row);
        if (location < 0) {
            return List.of();
        }
        return annotations.getUserComments(location).stream()
                .map(comment -> AnnotationColors.of(comment, annotations))
                .collect(Collectors.toList());
    }

    public boolean isRowAtCurrentInstruction(int row) {
        return listing.isRowAtCurrentInstruction(row);
    }

    public void memoryChanged(int from, int to) {
        listing.memoryChanged(from, to);
        fireTableDataChanged();
    }

    public int guessPreviousInstructionLocation() {
        return listing.guessPreviousInstructionLocation();
    }
}
