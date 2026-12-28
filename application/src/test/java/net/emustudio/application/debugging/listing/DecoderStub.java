/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
