/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.rasp.api;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.memory.rasp.gui.Disassembler;

import javax.annotation.concurrent.ThreadSafe;
import java.util.List;
import java.util.Optional;

/**
 * Context of the RASP memory.
 */
@ThreadSafe
@SuppressWarnings("unused")
public interface RaspMemoryContext extends MemoryContext<Integer> {
    Optional<RaspLabel> getLabel(int address);

    void setLabels(List<RaspLabel> labels);

    /**
     * Immutable list of the program's configured input values.
     */
    List<Integer> getInputs();

    void setInputs(List<Integer> inputs);

    @Override
    default Class<Integer> getCellTypeClass() {
        return Integer.class;
    }

    default boolean isInstruction(int opcode) {
        return Disassembler.isInstruction(opcode);
    }

    default Optional<String> disassembleMnemo(int opcode) {
        return Disassembler.disassembleMnemo(opcode);
    }
}
