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
