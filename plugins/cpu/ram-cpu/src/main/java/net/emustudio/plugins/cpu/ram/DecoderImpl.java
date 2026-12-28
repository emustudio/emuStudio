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
