/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087.api;

import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.memory.MemoryContext;

/**
 * Signals and bus transfers at an Intel 8087 socket.
 * The host calls this context on the emulation thread and advances it for every elapsed clock,
 * including clocks granted to another device.
 */
public interface Coprocessor8087 extends Context {
    boolean isInstalled();

    /**
     * Deliver the decoded opcode and ModR/M. Addresses are physical.
     * A negative operand address indicates a register form. Otherwise firstWord is the CPU's dummy read.
     */
    void escape(int opcode, int modRm, int instructionAddress, int operandAddress, int firstWord);

    /**
     * Sample BUSY while the host CPU is executing WAIT.
     */
    boolean testWhileWaiting();

    boolean interruptRequested();

    void advance(int clocks);

    boolean isBusRequested();

    /**
     * Grant one clock on the host's physical memory bus.
     * Returns true while a byte or word transfer still owns the bus.
     */
    boolean grantBusCycle(MemoryContext<Byte> memory, boolean wideBus);
}
