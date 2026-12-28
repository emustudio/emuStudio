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
package net.emustudio.application.debugging.listing;

import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;

/**
 * Decodes instructions which end where the given next positions say. A next position -1 means the address is outside
 * the memory.
 */
class DecoderStub implements Decoder {
    private final int[] nextPositions;

    DecoderStub(int memorySize, int... nextPositions) {
        if (memorySize < nextPositions.length) {
            throw new IllegalArgumentException("Memory size < instruction.length");
        }

        this.nextPositions = new int[memorySize];
        System.arraycopy(nextPositions, 0, this.nextPositions, 0, nextPositions.length);
    }

    void set(int address, int value) {
        nextPositions[address] = value;
    }

    @Override
    public DecodedInstruction decode(int address) {
        if (nextPositions[address] == -1) {
            throw new IndexOutOfBoundsException();
        }
        return new DecodedInstruction(address, nextPositions[address] - address, "", new byte[0]);
    }
}
