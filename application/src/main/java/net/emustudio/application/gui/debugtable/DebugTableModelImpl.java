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

import net.emustudio.application.debugging.listing.DebugListing;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.Evaluation;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;

import javax.swing.event.TableModelEvent;
import java.util.List;

/**
 * Debugger table filled by the decoder of the CPU. Columns are expressions evaluated at the address of each row; if the
 * CPU supports breakpoints, the first column shows them and a click adds or removes a breakpoint of the user.
 *
 * @see DebugListing
 */
public class DebugTableModelImpl extends DebugTableModel {
    private final DebugListing listing;

    /**
     * Creates an empty table for a computer without a CPU.
     *
     * @param columns columns of the debugger
     */
    public DebugTableModelImpl(List<DebuggingImpl.Column> columns) {
        this.listing = new DebugListing(columns);
    }

    public DebugTableModelImpl(CPU cpu, CPUContext cpuContext, List<DebuggingImpl.Column> columns,
                               AnnotationStore annotations, AnnotationOwners owners) {
        this.listing = new DebugListing(cpu, cpuContext, columns, annotations, owners);
    }

    @Override
    public void setMaxRows(int maxRows) {
        if (listing.hasCpu()) {
            listing.setMaxRows(maxRows);
            fireTableChanged(new TableModelEvent(this));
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
    public String getColumnName(int col) {
        return listing.getColumnName(col);
    }

    @Override
    public Class<?> getColumnClass(int columnIndex) {
        return listing.isBreakpointColumn(columnIndex) ? Boolean.class : Evaluation.class;
    }

    @Override
    public void previousPage() {
        if (listing.hasCpu()) {
            listing.previousPage();
            fireTableDataChanged();
        }
    }

    @Override
    public void seekBackwardPage(final int value) {
        if (listing.hasCpu()) {
            listing.seekBackwardPage(value);
            fireTableDataChanged();
        }
    }

    @Override
    public void firstPage() {
        if (listing.hasCpu()) {
            listing.firstPage();
            fireTableDataChanged();
        }
    }

    @Override
    public void nextPage() {
        if (listing.hasCpu()) {
            listing.nextPage();
            fireTableDataChanged();
        }
    }

    @Override
    public void seekForwardPage(final int value) {
        if (listing.hasCpu()) {
            listing.seekForwardPage(value);
            fireTableDataChanged();
        }
    }

    @Override
    public void lastPage() {
        if (listing.hasCpu()) {
            listing.lastPage();
            fireTableDataChanged();
        }
    }

    @Override
    public void currentPage() {
        if (listing.hasCpu()) {
            listing.currentPage();
            fireTableDataChanged();
        }
    }

    @Override
    public int getLocationAt(int rowIndex) {
        return listing.getLocationAt(rowIndex);
    }

    @Override
    public String formatAddress(int location) {
        return listing.formatAddress(location);
    }

    @Override
    public int getCommentColumn() {
        return listing.getCommentColumn();
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        return listing.getValueAt(rowIndex, columnIndex);
    }

    @Override
    public void setValueAt(Object value, int rowIndex, int columnIndex) {
        if (listing.isBreakpointColumn(columnIndex) && value instanceof Boolean
                && listing.setBreakpoint(rowIndex, (Boolean) value)) {
            fireTableCellUpdated(rowIndex, columnIndex);
        }
    }

    @Override
    public boolean isCellEditable(int rowIndex, int columnIndex) {
        return listing.isCellEditable(rowIndex, columnIndex);
    }

    @Override
    public String getToolTipAt(int rowIndex, int columnIndex) {
        return listing.getToolTipAt(rowIndex, columnIndex);
    }

    @Override
    public boolean isRowAtCurrentInstruction(int rowIndex) {
        return listing.isRowAtCurrentInstruction(rowIndex);
    }

    @Override
    public void memoryChanged(int from, int to) {
        listing.memoryChanged(from, to);
        fireTableDataChanged();
    }

    @Override
    public int guessPreviousInstructionLocation() {
        return listing.guessPreviousInstructionLocation();
    }
}
