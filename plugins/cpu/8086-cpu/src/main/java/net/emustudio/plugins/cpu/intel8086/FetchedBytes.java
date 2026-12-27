/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;

/**
 * The bytes the CPU took from its prefetch queue for the last instruction, at locations 0 to 14.
 * The queue can hold bytes that memory no longer contains.
 */
final class FetchedBytes extends AbstractMemoryContext<Byte> {
    private final Instruction instruction;

    FetchedBytes(Instruction instruction) {
        this.instruction = instruction;
    }

    @Override
    public String getName() {
        return "Fetched 8086 instruction";
    }

    @Override
    public Byte read(int location) {
        return location < instruction.length ? (byte) instruction.fetched(location) : 0;
    }

    @Override
    public Byte[] read(int location, int count) {
        Byte[] cells = new Byte[count];
        for (int i = 0; i < count; i++) cells[i] = read(location + i);
        return cells;
    }

    @Override
    public void write(int location, Byte value) {
        throw new UnsupportedOperationException("Fetched instruction bytes are read-only");
    }

    @Override
    public void write(int location, Byte[] values, int count) {
        throw new UnsupportedOperationException("Fetched instruction bytes are read-only");
    }

    @Override
    public Class<Byte> getCellTypeClass() {
        return Byte.class;
    }

    @Override
    public void clear() {
        throw new UnsupportedOperationException("Fetched instruction bytes are read-only");
    }

    // The decoder re-reads as many bytes as its cached instruction had, even for a shorter instruction.
    @Override
    public int getSize() {
        return Instruction.MAX_BYTES;
    }
}
