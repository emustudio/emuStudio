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
package net.emustudio.application.debugging;

import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;

import java.util.Optional;

/**
 * The computer as built-in symbols see it. Methods throw {@link EvaluationException} if the value does not exist.
 */
interface Machine {

    /**
     * @return width of addresses of the CPU; 16 without a CPU
     */
    int addressBits();

    long pc();

    String state();

    String frequency();

    /**
     * @return the instruction; empty if it is not valid or the address is outside memory
     * @throws EvaluationException if there is no CPU
     */
    Optional<DecodedInstruction> tryDecode(long address);

    default DecodedInstruction decode(long address) {
        return tryDecode(address).orElseThrow(() -> new EvaluationException("no instruction at the address"));
    }

    /**
     * @return address after the instruction, modulo the size of the address space
     */
    long next(long address);

    String annotations(long address, Annotations.Kind kind, String separator);
}
