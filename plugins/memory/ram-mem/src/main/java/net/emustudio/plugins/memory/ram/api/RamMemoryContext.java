/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ram.api;

import net.emustudio.emulib.plugin.memory.MemoryContext;

import javax.annotation.concurrent.ThreadSafe;
import java.util.List;
import java.util.Optional;

@ThreadSafe
public interface RamMemoryContext extends MemoryContext<RamInstruction> {

    @Override
    default Class<RamInstruction> getCellTypeClass() {
        return RamInstruction.class;
    }

    Optional<RamLabel> getLabel(int address);

    void setLabels(List<RamLabel> labels);

    /**
     * Immutable list of the program's configured input values.
     */
    List<RamValue> getInputs();

    void setInputs(List<RamValue> inputs);
}
