/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.ram;

import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamMemoryContext;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * Decodes the instruction in one memory cell. RAM instructions are not made of bytes, so the opcode is empty.
 */
@ThreadSafe
class DecoderImpl implements Decoder {
    private static final byte[] NO_BYTES = new byte[0];

    private final RamMemoryContext memory;

    DecoderImpl(RamMemoryContext memory) {
        this.memory = Objects.requireNonNull(memory);
    }

    @Override
    public DecodedInstruction decode(int address) throws InvalidInstructionException {
        RamInstruction instruction = memory.peek(address);
        if (instruction == null) {
            throw new InvalidInstructionException("No instruction at address " + address);
        }
        return new DecodedInstruction(address, 1, instruction.toString(), NO_BYTES);
    }
}
