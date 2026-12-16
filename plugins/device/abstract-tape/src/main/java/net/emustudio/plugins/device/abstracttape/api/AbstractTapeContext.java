/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.abstracttape.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

import javax.annotation.concurrent.ThreadSafe;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Public API of the abstract tape.
 * <p>
 * The tape head can move to the left, or to the right. If a tape is left-bounded, it cannot move to the left
 * beyond the first symbol.
 * <p>
 * Symbols are indexed from 0.
 * A CPU must set up the tape (set the title, etc.).
 */
@SuppressWarnings("unused")
@ThreadSafe
public interface AbstractTapeContext extends DeviceContext<Optional<TapeSymbol>, TapeSymbol> {
    @Override
    default Class<? super Optional<TapeSymbol>> getReadType() {
        return Optional.class;
    }

    @Override
    default Class<TapeSymbol> getWriteType() {
        return TapeSymbol.class;
    }


    /**
     * Clear content of the tape.
     */
    void clear();

    /**
     * Accept only specific tape symbol types.
     * <p>
     * If the tape encounters symbol of unsupported type, it will throw on reading. Unsupported inputs provided by user
     * will be disallowed.
     *
     * @param types accepted types
     */
    void setAcceptTypes(TapeSymbol.Type... types);

    /**
     * Gets accepted tape symbol types.
     *
     * @return accepted tape symbol types
     */
    Set<TapeSymbol.Type> getAcceptedTypes();

    /**
     * Determine if the tape is left-bounded.
     *
     * @return true - left-bounded, false - unbounded.
     */
    boolean isLeftBounded();

    /**
     * Set this tape to left-bounded or unbounded.
     *
     * @param bounded true if the tape should be left-bounded,
     *                false if unbounded.
     */
    void setLeftBounded(boolean bounded);

    /**
     * Move the tape one symbol to the left.
     * <p>
     * If the tape is left-bounded and the old position is 0, tape won't move. Otherwise the tape
     * will expand to the left - add new empty symbol to position 0 and shift the rest of the content to the right.
     *
     * @return true if the tape has been moved; false otherwise (if it is left-bounded and the position is 0).
     */
    boolean moveLeft();

    /**
     * Move tape to the right. If the tape is too short, it is expanded to the right (added new empty symbol).
     */
    void moveRight();

    /**
     * Allow or disallow to edit the tape.
     * <p>
     * If the tape is editable, the user (in GUI) can add, modify or remove symbols from the tape.
     * Otherwise, it is driven only by the CPU.
     *
     * @param editable true if yes, false if not.
     */
    void setEditable(boolean editable);

    /**
     * Get symbol at index.
     *
     * @param index 0-based index; max value = Math.max(0, getSize() - 1)
     * @return symbol at index
     */
    Map.Entry<Integer, TapeSymbol> getSymbolAtIndex(int index);

    /**
     * Get symbol at the specified position.
     *
     * @param position position in the tape, starting from 0
     * @return symbol at given position; or Optional.empty() if the position is out of bounds
     */
    @Override
    Optional<TapeSymbol> readData(int position);

    /**
     * Set symbol at the specified position.
     *
     * @param position position in the tape, starting from 0
     * @param symbol   symbol value
     * @throws IllegalArgumentException if the symbol type is not among accepted ones, or position is < 0
     */
    @Override
    void writeData(int position, TapeSymbol symbol);

    /**
     * Remove symbol at given position
     * Head position is preserved.
     *
     * @param position symbol position in the tape
     * @throws IllegalArgumentException if position < 0
     */
    void removeSymbolAt(int position);

    /**
     * Sets whether the symbol at which the head is pointing should be "highlighted" in GUI.
     *
     * @param highlight true if yes; false otherwise.
     */
    void setHighlightHeadPosition(boolean highlight);

    /**
     * Seths whether the tape should be cleared at emulation reset.
     *
     * @param clear true if yes; false otherwise.
     */
    void setClearAtReset(boolean clear);

    /**
     * Set title (purpose) of the tape.
     *
     * @param title title of the tape
     */
    void setTitle(String title);

    /**
     * Determines if the symbol positions should be displayed in GUI.
     *
     * @return true if yes; false otherwise
     */
    boolean getShowPositions();

    /**
     * Set whether the symbol positions should be displayed in GUI.
     *
     * @param showPositions true if yes; false otherwise.
     */
    void setShowPositions(boolean showPositions);

    /**
     * Get the tape head position.
     *
     * @return current position in the tape; starts from 0
     */
    int getHeadPosition();

    /**
     * Get the size of the tape
     *
     * @return tape size
     */
    int getSize();

    /**
     * Determine if the tape is empty.
     *
     * @return true if the tape is empty; false otherwise.
     */
    boolean isEmpty();

    /**
     * Writes at the current head position.
     *
     * @throws IllegalArgumentException if the symbol type is not among accepted ones
     */
    void writeHead(TapeSymbol value);

    /**
     * Reads the symbol at the current head, or {@link TapeSymbol#EMPTY} at a blank position.
     */
    TapeSymbol readHead();
}
