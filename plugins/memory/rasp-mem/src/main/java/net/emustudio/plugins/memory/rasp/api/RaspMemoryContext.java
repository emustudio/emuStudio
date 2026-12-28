/* SPDX-FileCopyrightText: 2016-2017 Michal Šipoš
   SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.rasp.api;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.jcip.annotations.ThreadSafe;

import java.util.List;
import java.util.Optional;

/**
 * Memory of the RASP machine. It holds both the program and the registers; a cell holds an integer.
 * <p>
 * Besides the cells, the memory keeps the labels and the input of the loaded program.
 */
@ThreadSafe
public interface RaspMemoryContext extends MemoryContext<Integer> {

    /**
     * Number of cells.
     */
    int SIZE = 65536;

    @Override
    default Class<Integer> getCellType() {
        return Integer.class;
    }

    /**
     * Returns the numbers which the loaded program wants on the input tape.
     *
     * @return the numbers; empty if the program does not say
     */
    List<Integer> getInputs();

    /**
     * Returns the label of an address.
     *
     * @param address the address
     * @return the label, or empty if the address has none
     */
    Optional<RaspLabel> getLabel(int address);
}
