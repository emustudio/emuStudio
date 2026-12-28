/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.rasp;

import net.emustudio.plugins.memory.rasp.api.RaspInstruction;
import net.jcip.annotations.Immutable;

import java.util.Optional;

/**
 * Cells of the memory, read as instructions from the entry point on.
 * <p>
 * The memory does not know which cells are instructions. The cells before the entry point are taken as registers, and
 * the instructions follow each other from the entry point until a cell which is not an operation code.
 */
@Immutable
public final class Disassembly {
    private final int[] cells;
    private final String[] instructions;

    Disassembly(int[] cells, int entryPoint) {
        this.cells = cells;
        this.instructions = new String[cells.length];
        int address = entryPoint;
        while (address < cells.length) {
            Optional<RaspInstruction> instruction = RaspInstruction.fromCode(cells[address]);
            if (instruction.isEmpty()) {
                break;
            }
            int length = instruction.get().getLength();
            int operand = (length > 1 && address + 1 < cells.length) ? cells[address + 1] : 0;
            instructions[address] = instruction.get().format(operand);
            address += length;
        }
    }

    public int size() {
        return cells.length;
    }

    public int getValue(int address) {
        return cells[address];
    }

    /**
     * Returns the instruction which starts at an address.
     *
     * @param address the address
     * @return the instruction; empty if no instruction starts there
     */
    public Optional<String> getInstruction(int address) {
        return Optional.ofNullable(instructions[address]);
    }
}
