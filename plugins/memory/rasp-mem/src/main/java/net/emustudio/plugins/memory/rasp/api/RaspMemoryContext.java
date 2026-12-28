/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2016-2017  Michal Šipoš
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
