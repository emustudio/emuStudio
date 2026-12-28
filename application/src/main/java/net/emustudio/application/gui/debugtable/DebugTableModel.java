/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;


import javax.swing.table.AbstractTableModel;

public abstract class DebugTableModel extends AbstractTableModel {

    public abstract void previousPage();

    public abstract void seekBackwardPage(int value);

    public abstract void firstPage();

    public abstract void nextPage();

    public abstract void seekForwardPage(int value);

    public abstract void lastPage();

    public abstract void currentPage();

    public abstract boolean isRowAtCurrentInstruction(int rowIndex);

    public abstract void memoryChanged(int from, int to);

    public abstract int guessPreviousInstructionLocation();

    public abstract void setMaxRows(int maxRows);

    /**
     * @param rowIndex row
     * @return address of the instruction in the row, or -1 if the row is empty
     */
    public abstract int getLocationAt(int rowIndex);

    /**
     * @return address as the debugger shows it
     */
    public abstract String formatAddress(int location);

    /**
     * @return index of the column with comments, or -1 if there is none
     */
    public abstract int getCommentColumn();

    /**
     * @return tool tip of a cell, or null
     */
    public String getToolTipAt(int rowIndex, int columnIndex) {
        return null;
    }
}
