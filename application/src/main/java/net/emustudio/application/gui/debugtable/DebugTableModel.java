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
