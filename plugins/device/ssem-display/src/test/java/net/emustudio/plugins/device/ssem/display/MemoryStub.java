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
package net.emustudio.plugins.device.ssem.display;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;

import java.util.Arrays;

/**
 * Memory of 32 lines of the SSEM.
 */
public class MemoryStub extends AbstractMemoryContext<Byte> {
    private final Byte[] cells = new Byte[128];

    public MemoryStub() {
        Arrays.fill(cells, (byte) 0);
    }

    @Override
    public Byte read(int address) {
        return cells[address];
    }

    @Override
    public Byte[] read(int address, int count) {
        Byte[] result = new Byte[count];
        System.arraycopy(cells, address, result, 0, count);
        return result;
    }

    @Override
    public void write(int address, Byte value) {
        cells[address] = value;
        notifyMemoryChanged(address, address);
    }

    @Override
    public void write(int address, Byte[] values) {
        System.arraycopy(values, 0, cells, address, values.length);
        notifyMemoryChanged(address, address + values.length - 1);
    }

    @Override
    public Byte peek(int address) {
        return cells[address];
    }

    @Override
    public Class<Byte> getCellType() {
        return Byte.class;
    }

    /**
     * Sets a line, as the SSEM memory stores it.
     *
     * @param line line
     * @param bits bits of the line; bit 0 is the leftmost dot
     */
    public void writeLine(int line, int bits) {
        Byte[] word = new Byte[4];
        Numbers.writeInt(bits, word, Numbers.Strategy.REVERSE_BITS);
        write(line * 4, word);
    }
}
