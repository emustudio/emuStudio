/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ram.api;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.jcip.annotations.ThreadSafe;

import java.util.List;
import java.util.Optional;

/**
 * Program memory of the RAM machine. A cell holds an instruction, or null if it is empty.
 * <p>
 * Besides the instructions, the memory keeps the labels and the input of the loaded program.
 */
@ThreadSafe
public interface RamMemoryContext extends MemoryContext<RamInstruction> {

    /**
     * Number of cells.
     */
    int SIZE = 65536;

    @Override
    default Class<RamInstruction> getCellType() {
        return RamInstruction.class;
    }

    /**
     * Returns the symbols which the loaded program wants on the input tape.
     *
     * @return the symbols; empty if the program does not say
     */
    List<RamValue> getInputs();

    /**
     * Returns the label of an address.
     *
     * @param address the address
     * @return the label, or empty if the address has none
     */
    Optional<RamLabel> getLabel(int address);
}
