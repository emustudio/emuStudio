/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.testplugins.memory;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;

import java.util.Arrays;

final class MemoryCells extends AbstractMemoryContext<Byte> {
    private final byte[] cells = new byte[0x10000];

    @Override
    public Byte read(int address) {
        return cells[address];
    }

    @Override
    public Byte[] read(int address, int count) {
        if (address < 0 || count < 0 || address + count > cells.length) {
            throw new IndexOutOfBoundsException(address + ".." + (address + count));
        }
        return Numbers.nativeBytesToBytes(Arrays.copyOfRange(cells, address, address + count));
    }

    @Override
    public void write(int address, Byte value) {
        cells[address] = value;
        notifyMemoryChanged(address, address);
    }

    @Override
    public void write(int address, Byte[] values) {
        if (address < 0 || address + values.length > cells.length) {
            throw new IndexOutOfBoundsException(address + ".." + (address + values.length));
        }
        for (int i = 0; i < values.length; i++) {
            cells[address + i] = values[i];
        }
        if (values.length > 0) {
            notifyMemoryChanged(address, address + values.length - 1);
        }
    }

    @Override
    public Byte peek(int address) {
        return cells[address];
    }

    @Override
    public Class<Byte> getCellType() {
        return Byte.class;
    }
}
