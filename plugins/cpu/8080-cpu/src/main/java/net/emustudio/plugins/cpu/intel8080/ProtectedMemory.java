/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.jcip.annotations.NotThreadSafe;

import java.util.Objects;

/**
 * Memory which ignores writes, because the front panel protects it.
 */
@NotThreadSafe
final class ProtectedMemory implements MemoryContext<Byte> {
    private final MemoryContext<Byte> memory;
    private byte lastWritten;

    ProtectedMemory(MemoryContext<Byte> memory) {
        this.memory = Objects.requireNonNull(memory);
    }

    /**
     * @return the last byte which the CPU tried to write
     */
    byte getLastWritten() {
        return lastWritten;
    }

    @Override
    public Byte read(int address) {
        return memory.read(address);
    }

    @Override
    public Byte[] read(int address, int count) {
        return memory.read(address, count);
    }

    @Override
    public void write(int address, Byte value) {
        lastWritten = value;
    }

    @Override
    public void write(int address, Byte[] values) {
        lastWritten = values[values.length - 1];
    }

    @Override
    public Byte peek(int address) {
        return memory.peek(address);
    }

    @Override
    public Class<Byte> getCellType() {
        return memory.getCellType();
    }

    @Override
    public void addMemoryListener(MemoryListener listener) {
        memory.addMemoryListener(listener);
    }

    @Override
    public void removeMemoryListener(MemoryListener listener) {
        memory.removeMemoryListener(listener);
    }
}
