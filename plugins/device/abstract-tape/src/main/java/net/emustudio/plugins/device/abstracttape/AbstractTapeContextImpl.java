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
package net.emustudio.plugins.device.abstracttape;

import net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext;
import net.emustudio.plugins.device.abstracttape.api.TapeSymbol;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;

@ThreadSafe
public class AbstractTapeContextImpl implements AbstractTapeContext {
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private volatile Set<TapeSymbol.Type> acceptedTypes = Set.of(TapeSymbol.Type.NUMBER, TapeSymbol.Type.STRING);
    private volatile String title;
    private volatile boolean leftBounded;
    private volatile boolean editable = true;
    private volatile boolean highlightHeadPosition = true;
    private volatile boolean clearAtReset = true;

    @GuardedBy("this")
    private final TreeMap<Integer, TapeSymbol> content = new TreeMap<>();
    @GuardedBy("this")
    private int head;

    public AbstractTapeContextImpl(String title) {
        this.title = Objects.requireNonNull(title);
    }

    /**
     * Adds a listener which is called after any change of the tape: symbols, head, title or editability.
     * The listener is called by the thread which made the change.
     *
     * @param listener the listener
     */
    public void addChangeListener(Runnable listener) {
        listeners.add(Objects.requireNonNull(listener));
    }

    @Override
    public TapeSymbol read(int address) {
        synchronized (this) {
            return content.getOrDefault(head, TapeSymbol.EMPTY);
        }
    }

    @Override
    public void write(int address, TapeSymbol value) {
        checkAccepted(value);
        synchronized (this) {
            put(head, value);
        }
        fireChange();
    }

    @Override
    public void clear() {
        synchronized (this) {
            content.clear();
            head = 0;
        }
        fireChange();
    }

    @Override
    public void rewind() {
        synchronized (this) {
            head = 0;
        }
        fireChange();
    }

    public void reset() {
        if (clearAtReset) {
            clear();
        } else {
            rewind();
        }
    }

    @Override
    public void setAcceptTypes(TapeSymbol.Type... types) {
        acceptedTypes = Set.of(types);
    }

    @Override
    public Set<TapeSymbol.Type> getAcceptedTypes() {
        return acceptedTypes;
    }

    @Override
    public boolean isLeftBounded() {
        return leftBounded;
    }

    @Override
    public void setLeftBounded(boolean bounded) {
        this.leftBounded = bounded;
    }

    @Override
    public boolean moveLeft() {
        synchronized (this) {
            if (head > 0) {
                head--;
            } else if (leftBounded) {
                return false;
            } else {
                shiftRight(0);
            }
        }
        fireChange();
        return true;
    }

    @Override
    public void moveRight() {
        synchronized (this) {
            head++;
        }
        fireChange();
    }

    @Override
    public void setEditable(boolean editable) {
        this.editable = editable;
        fireChange();
    }

    @Override
    public boolean isEditable() {
        return editable;
    }

    @Override
    public Optional<TapeSymbol> getSymbolAt(int position) {
        synchronized (this) {
            return Optional.ofNullable(content.get(position));
        }
    }

    @Override
    public void setSymbolAt(int position, TapeSymbol symbol) {
        checkPosition(position);
        checkAccepted(symbol);
        synchronized (this) {
            put(position, symbol);
        }
        fireChange();
    }

    @Override
    public void removeSymbolAt(int position) {
        checkPosition(position);
        synchronized (this) {
            content.remove(position);
        }
        fireChange();
    }

    /**
     * Puts a symbol to the given cell and moves the symbols from that cell on one cell to the right. If the head is
     * at or after the cell, it moves too.
     *
     * @param position the cell
     * @param symbol   the symbol
     */
    public void insertAt(int position, TapeSymbol symbol) {
        checkPosition(position);
        checkAccepted(symbol);
        synchronized (this) {
            shiftRight(position);
            if (head >= position) {
                head++;
            }
            put(position, symbol);
        }
        fireChange();
    }

    /**
     * Removes the given cell. The symbols after it move one cell to the left. If the head is after the cell, it moves
     * too.
     *
     * @param position the cell
     */
    public void deleteAt(int position) {
        checkPosition(position);
        synchronized (this) {
            content.remove(position);
            TreeMap<Integer, TapeSymbol> tail = new TreeMap<>(content.tailMap(position));
            content.keySet().removeAll(tail.keySet());
            for (Map.Entry<Integer, TapeSymbol> entry : tail.entrySet()) {
                content.put(entry.getKey() - 1, entry.getValue());
            }
            if (head > position) {
                head--;
            }
        }
        fireChange();
    }

    /**
     * Writes a symbol after the last symbol of the tape.
     *
     * @param symbol the symbol
     */
    public void append(TapeSymbol symbol) {
        checkAccepted(symbol);
        synchronized (this) {
            put(content.isEmpty() ? 0 : content.lastKey() + 1, symbol);
        }
        fireChange();
    }

    @Override
    public void setHighlightHeadPosition(boolean highlight) {
        this.highlightHeadPosition = highlight;
        fireChange();
    }

    public boolean isHighlightHeadPosition() {
        return highlightHeadPosition;
    }

    @Override
    public void setClearAtReset(boolean clear) {
        this.clearAtReset = clear;
    }

    @Override
    public void setTitle(String title) {
        this.title = Objects.requireNonNull(title);
        fireChange();
    }

    @Override
    public String getTitle() {
        return title;
    }

    @Override
    public int getHeadPosition() {
        synchronized (this) {
            return head;
        }
    }

    @Override
    public int getSize() {
        synchronized (this) {
            return content.isEmpty() ? 0 : content.lastKey() + 1;
        }
    }

    @Override
    public boolean isEmpty() {
        synchronized (this) {
            return content.isEmpty();
        }
    }

    /**
     * Returns the tape as lines of text: line i holds the symbol at cell i, an empty line is an empty cell.
     *
     * @return the lines, up to the last symbol
     */
    public List<String> toLines() {
        synchronized (this) {
            int size = content.isEmpty() ? 0 : content.lastKey() + 1;
            List<String> lines = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                lines.add(content.getOrDefault(i, TapeSymbol.EMPTY).toText());
            }
            return lines;
        }
    }

    /**
     * Replaces the content of the tape with the lines of a text file (see {@link #toLines()}) and moves the head to
     * cell 0.
     *
     * @param file the file
     * @throws IOException if the file cannot be read, or it has a symbol which the tape does not accept
     */
    public void load(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        TreeMap<Integer, TapeSymbol> symbols = new TreeMap<>();
        for (int i = 0; i < lines.size(); i++) {
            TapeSymbol symbol = TapeSymbol.guess(lines.get(i));
            if (symbol.isEmpty()) {
                continue;
            }
            if (!acceptedTypes.contains(symbol.type)) {
                throw new IOException(file + ", line " + (i + 1) + ": the tape does not accept " + describe(symbol));
            }
            symbols.put(i, symbol);
        }
        synchronized (this) {
            content.clear();
            content.putAll(symbols);
            head = 0;
        }
        fireChange();
    }

    public void save(Path file) throws IOException {
        Files.write(file, toLines(), StandardCharsets.UTF_8);
    }

    @GuardedBy("this")
    private void put(int position, TapeSymbol symbol) {
        if (symbol.isEmpty()) {
            content.remove(position);
        } else {
            content.put(position, symbol);
        }
    }

    @GuardedBy("this")
    private void shiftRight(int from) {
        TreeMap<Integer, TapeSymbol> tail = new TreeMap<>(content.tailMap(from));
        content.keySet().removeAll(tail.keySet());
        for (Map.Entry<Integer, TapeSymbol> entry : tail.descendingMap().entrySet()) {
            content.put(entry.getKey() + 1, entry.getValue());
        }
    }

    private void checkAccepted(TapeSymbol symbol) {
        Objects.requireNonNull(symbol);
        if (!symbol.isEmpty() && !acceptedTypes.contains(symbol.type)) {
            throw new IllegalArgumentException("The tape does not accept " + describe(symbol));
        }
    }

    private static void checkPosition(int position) {
        if (position < 0) {
            throw new IllegalArgumentException("Position must be >= 0. Was: " + position);
        }
    }

    private static String describe(TapeSymbol symbol) {
        return (symbol.type == TapeSymbol.Type.NUMBER ? "numbers" : "strings") + " (" + symbol.toText() + ")";
    }

    private void fireChange() {
        for (Runnable listener : listeners) {
            listener.run();
        }
    }
}
