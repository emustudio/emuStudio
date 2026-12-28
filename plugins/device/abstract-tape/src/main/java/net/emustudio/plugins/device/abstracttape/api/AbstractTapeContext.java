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
package net.emustudio.plugins.device.abstracttape.api;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.jcip.annotations.ThreadSafe;

import java.util.Optional;
import java.util.Set;

/**
 * Public API of the abstract tape.
 * <p>
 * The tape is a sequence of cells, indexed from 0. A cell is either empty, or it holds a symbol. The head points at
 * one cell. If a tape is left-bounded, the head cannot move to the left of cell 0.
 * <p>
 * The tape does not know its role. A CPU looks the tape up by the ID of the connection (e.g. {@code input}) and sets
 * it up (title, accepted symbols, etc.) in its {@code initialize()}.
 */
@ThreadSafe
public interface AbstractTapeContext extends DeviceContext<TapeSymbol> {

    /**
     * Reads the symbol under the head.
     *
     * @param address ignored
     * @return the symbol, or {@link TapeSymbol#EMPTY} if the cell is empty
     */
    @Override
    TapeSymbol read(int address);

    /**
     * Writes a symbol under the head. The head does not move.
     *
     * @param address ignored
     * @param value   the symbol
     * @throws IllegalArgumentException if the tape does not accept the type of the symbol
     */
    @Override
    void write(int address, TapeSymbol value);

    /**
     * Removes all symbols and moves the head to cell 0.
     */
    void clear();

    /**
     * Moves the head to cell 0. The symbols stay.
     */
    void rewind();

    /**
     * Accepts only symbols of the given types. Both types are accepted at the beginning.
     *
     * @param types accepted types
     */
    void setAcceptTypes(TapeSymbol.Type... types);

    Set<TapeSymbol.Type> getAcceptedTypes();

    boolean isLeftBounded();

    /**
     * Sets whether the tape is left-bounded. A tape is not left-bounded at the beginning.
     *
     * @param bounded true if the head cannot move to the left of cell 0
     */
    void setLeftBounded(boolean bounded);

    /**
     * Moves the head one cell to the left.
     * <p>
     * If the head is at cell 0 and the tape is not left-bounded, the tape gets a new empty cell 0 and all symbols
     * move one cell to the right.
     *
     * @return false if the head is at cell 0 of a left-bounded tape and did not move; true otherwise
     */
    boolean moveLeft();

    /**
     * Moves the head one cell to the right.
     */
    void moveRight();

    /**
     * Sets whether the user can change the symbols in the tape window. The tape is editable at the beginning.
     *
     * @param editable true if the user can change the tape
     */
    void setEditable(boolean editable);

    boolean isEditable();

    /**
     * Returns the symbol at the given cell.
     *
     * @param position the cell
     * @return the symbol, or empty if the cell is empty
     */
    Optional<TapeSymbol> getSymbolAt(int position);

    /**
     * Writes a symbol to the given cell. The head does not move.
     *
     * @param position the cell
     * @param symbol   the symbol; {@link TapeSymbol#EMPTY} empties the cell
     * @throws IllegalArgumentException if the position is negative or the tape does not accept the type of the symbol
     */
    void setSymbolAt(int position, TapeSymbol symbol);

    /**
     * Empties the given cell. Other symbols do not move.
     *
     * @param position the cell
     * @throws IllegalArgumentException if the position is negative
     */
    void removeSymbolAt(int position);

    /**
     * Sets whether the tape window highlights the cell under the head. It does at the beginning.
     *
     * @param highlight true to highlight the cell under the head
     */
    void setHighlightHeadPosition(boolean highlight);

    /**
     * Sets whether a reset of the emulation clears the tape. Otherwise, the reset only moves the head to cell 0.
     * The tape is cleared at reset at the beginning.
     *
     * @param clear true to clear the tape at reset
     */
    void setClearAtReset(boolean clear);

    /**
     * Sets the title of the tape. The tape window and the outputs of the tape use it.
     *
     * @param title the title, e.g. "Input tape"
     */
    void setTitle(String title);

    String getTitle();

    int getHeadPosition();

    /**
     * Returns the number of cells up to the last symbol.
     *
     * @return the position of the last symbol plus one; 0 if the tape is empty
     */
    int getSize();

    boolean isEmpty();

    @Override
    default Class<TapeSymbol> getDataType() {
        return TapeSymbol.class;
    }

    @Override
    default boolean canRead() {
        return true;
    }

    @Override
    default boolean canWrite() {
        return true;
    }
}
