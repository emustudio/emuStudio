/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
