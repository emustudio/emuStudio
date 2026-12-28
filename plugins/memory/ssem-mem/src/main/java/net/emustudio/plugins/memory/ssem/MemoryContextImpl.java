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
package net.emustudio.plugins.memory.ssem;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Arrays;

/**
 * Memory of the SSEM: 32 lines of 32 bits, 4 bytes per line.
 * <p>
 * Bit {@code i} of a line is bit {@code 7 - i % 8} of byte {@code i / 8}; it is the bit {@code i} of the word which the
 * CPU reads with {@link Numbers.Strategy#REVERSE_BITS}. The bit 0 is the leftmost one on the CRT.
 */
@ThreadSafe
public class MemoryContextImpl extends AbstractMemoryContext<Byte> {
    public static final int LINES = 32;
    public static final int NUMBER_OF_CELLS = LINES * 4;

    @GuardedBy("this")
    private final byte[] cells = new byte[NUMBER_OF_CELLS];

    @Override
    public Byte read(int address) {
        return peek(address);
    }

    @Override
    public Byte[] read(int address, int count) {
        checkRange(address, count);
        byte[] copy;
        synchronized (this) {
            copy = Arrays.copyOfRange(cells, address, address + count);
        }
        return Numbers.nativeBytesToBytes(copy);
    }

    @Override
    public void write(int address, Byte value) {
        checkRange(address, 1);
        synchronized (this) {
            cells[address] = value;
        }
        notifyMemoryChanged(address, address);
    }

    @Override
    public void write(int address, Byte[] values) {
        checkRange(address, values.length);
        if (values.length == 0) {
            return;
        }
        synchronized (this) {
            for (int i = 0; i < values.length; i++) {
                cells[address + i] = values[i];
            }
        }
        notifyMemoryChanged(address, address + values.length - 1);
    }

    @Override
    public Byte peek(int address) {
        checkRange(address, 1);
        synchronized (this) {
            return cells[address];
        }
    }

    @Override
    public Class<Byte> getCellType() {
        return Byte.class;
    }

    /**
     * Reads a line as a word, without side effects.
     *
     * @param line line (0 - 31)
     * @return word; its bit 0 is the leftmost bit of the line
     * @throws IndexOutOfBoundsException if the line does not exist
     */
    public int peekWord(int line) {
        checkLine(line);
        byte[] word;
        synchronized (this) {
            word = Arrays.copyOfRange(cells, line * 4, line * 4 + 4);
        }
        return Numbers.readInt(word, Numbers.Strategy.REVERSE_BITS);
    }

    /**
     * Writes a word into a line.
     *
     * @param line line (0 - 31)
     * @param word word; its bit 0 is the leftmost bit of the line
     * @throws IndexOutOfBoundsException if the line does not exist
     */
    public void writeWord(int line, int word) {
        checkLine(line);
        Byte[] bytes = new Byte[4];
        Numbers.writeInt(word, bytes, Numbers.Strategy.REVERSE_BITS);
        write(line * 4, bytes);
    }

    /**
     * Sets all bits to 0.
     */
    public void clear() {
        synchronized (this) {
            Arrays.fill(cells, (byte) 0);
        }
        notifyMemoryChanged(0, NUMBER_OF_CELLS - 1);
    }

    private static void checkLine(int line) {
        if (line < 0 || line >= LINES) {
            throw new IndexOutOfBoundsException("Line " + line + " is out of the memory (0 - " + (LINES - 1) + ")");
        }
    }

    private static void checkRange(int address, int count) {
        if (address < 0 || count < 0 || address > NUMBER_OF_CELLS - count) {
            throw new IndexOutOfBoundsException("Addresses " + address + ".." + (address + count - 1)
                    + " are out of the memory (0 - " + (NUMBER_OF_CELLS - 1) + ")");
        }
    }
}
