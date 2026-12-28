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
package net.emustudio.plugins.device.zxspectrum.display;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryListener;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Memory of 64 KB which counts reads.
 */
public class MemoryStub implements MemoryContext<Byte> {
    private final Byte[] cells = new Byte[0x10000];
    private final List<MemoryListener> listeners = new CopyOnWriteArrayList<>();
    int reads;

    public MemoryStub() {
        Arrays.fill(cells, (byte) 0);
    }

    @Override
    public Byte read(int address) {
        reads++;
        return cells[address];
    }

    @Override
    public Byte[] read(int address, int count) {
        reads += count;
        return Arrays.copyOfRange(cells, address, address + count);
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

    @Override
    public void addMemoryListener(MemoryListener listener) {
        listeners.add(listener);
    }

    @Override
    public void removeMemoryListener(MemoryListener listener) {
        listeners.remove(listener);
    }

    int getMemoryListenersCount() {
        return listeners.size();
    }

    private void notifyMemoryChanged(int from, int to) {
        for (MemoryListener listener : listeners) {
            listener.memoryChanged(from, to);
        }
    }

    void write(int address, int value) {
        write(address, Byte.valueOf((byte) value));
    }
}
