/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.Evaluation;
import net.emustudio.application.debugging.listing.DebugListing;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;

import javax.swing.event.TableModelEvent;
import javax.swing.table.AbstractTableModel;
import java.util.List;

/**
 * Debugger table filled by the decoder of the CPU. Columns are expressions evaluated at the address of each row; if the
 * CPU supports breakpoints, the first column shows them and a click adds or removes a breakpoint of the user.
 *
 * @see DebugListing
 */
public class DebugTableModel extends AbstractTableModel {
    private final DebugListing listing;

    /**
     * Creates an empty table for a computer without a CPU.
     *
     * @param columns columns of the debugger
     */
    public DebugTableModel(List<DebuggingImpl.Column> columns) {
        this.listing = new DebugListing(columns);
    }

    public DebugTableModel(CPU cpu, CPUContext cpuContext, List<DebuggingImpl.Column> columns,
                           AnnotationStore annotations, AnnotationOwners owners) {
        this.listing = new DebugListing(cpu, cpuContext, columns, annotations, owners);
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
        return listing.getColumnCount();
    }

    @Override
    public String getColumnName(int column) {
        return listing.getColumnName(column);
    }

    @Override
    public Class<?> getColumnClass(int column) {
        return listing.isBreakpointColumn(column) ? Boolean.class : Evaluation.class;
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
        return listing.getValueAt(row, column);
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
        return listing.getToolTipAt(row, column);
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
