/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ssem;

import net.emustudio.emulib.plugin.compiler.payload.ByteBlock;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;

import java.util.Arrays;

public class MemoryContextImpl extends AbstractMemoryContext<Byte> {
    @Override
    public String getName() {
        return "SSEM memory";
    }

    public static final int NUMBER_OF_CELLS = 32 * 4;

    // byte type is atomic in JVM memory model
    private final Byte[] memory = new Byte[NUMBER_OF_CELLS];

    public MemoryContextImpl() {
        Arrays.fill(memory, (byte) 0);
    }

    void replaceProgram(ByteCode program) {
        var blocks = program.getBlocks();
        for (ByteBlock block : blocks) {
            int address = block.getAddress();
            int length = block.getData().length;
            if (address < 0 || address % 4 != 0 || length % 4 != 0 || length > getSize() - address) {
                throw new IllegalArgumentException("SSEM program must contain whole words within memory");
            }
        }
        clear();
        for (ByteBlock block : blocks) {
            write(block.getAddress(), Numbers.nativeBytesToBytes(block.getData()));
        }
    }

    @Override
    public void clear() {
        Arrays.fill(memory, (byte) 0);
        notifyMemoryContentChanged(-1); // notify that all memory has changed
    }

    @Override
    public Byte read(int from) {
        return memory[from];
    }

    @Override
    public Byte[] read(int from, int count) {
        int to = Math.min(memory.length, from + count);
        return Arrays.copyOfRange(memory, from, to);
    }

    @Override
    public void write(int to, Byte value) {
        memory[to] = value;
        notifyMemoryContentChanged(to);
    }

    @Override
    public void write(int to, Byte[] values, int count) {
        System.arraycopy(values, 0, memory, to, count);
        notifyMemoryContentChanged(to, to + count - 1);
    }

    @Override
    public Class<Byte> getCellTypeClass() {
        return Byte.class;
    }

    @Override
    public int getSize() {
        return memory.length;
    }

}
