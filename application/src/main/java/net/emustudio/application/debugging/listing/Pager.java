/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.listing;

/**
 * Splits instructions in the memory to pages of rows. The page with the current instruction has it in the middle row.
 */
abstract class Pager {

    abstract int getInstructionsPerPage();

    abstract void setInstructionsPerPage(int value);

    /**
     * @return address of the first instruction in the row, or -1 if the row is empty
     */
    abstract int rowToLocation(int currentLocation, int row);

    abstract boolean isRowAtCurrentInstruction(int row);

    abstract void pagePrevious();

    abstract void pageNext();

    abstract void pageFirst();

    abstract void pageLast();

    abstract void pageCurrent();

    /**
     * Shows an instruction in the middle row, without moving the current instruction.
     *
     * @param location address of the instruction; nothing happens if it is not in the memory
     */
    abstract void pageAt(int currentLocation, int location);
}
