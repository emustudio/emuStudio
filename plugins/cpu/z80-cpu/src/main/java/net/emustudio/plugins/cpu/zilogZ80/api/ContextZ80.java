/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80.api;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.jcip.annotations.ThreadSafe;

/**
 * Context of the Zilog Z80 CPU for devices.
 * <p>
 * Devices which work with the Intel 8080 can look up {@link Context8080}; the Z80 provides both contexts. Interrupts
 * signalled by {@link #signalInterrupt(byte[])} depend on the interrupt mode which the program sets:
 * <ul>
 *   <li>IM 0: the data is the instruction {@code RST n}, or {@code CALL nn} (0xCD, the low and the high byte of the
 *       address), as on the 8080. Other instructions are not supported and the interrupt is lost.</li>
 *   <li>IM 1: the data is ignored, the CPU calls 0038h.</li>
 *   <li>IM 2: the first byte is the low byte of the address in the table of interrupt routines; register I is the high
 *       byte.</li>
 * </ul>
 * Empty data means that nothing is on the data bus, so the CPU reads 0xFF.
 * <p>
 * Devices are attached to the port in the low byte of the I/O address, but {@link DeviceContext#read(int)} and
 * {@link DeviceContext#write(int, Object)} get the whole 16-bit address from the bus. Its high byte is register A for
 * {@code IN A,(n)} and {@code OUT (n),A}, and register B for the instructions which use register C. A device which needs
 * only the port number takes {@code address & 0xFF}.
 */
@ThreadSafe
public interface ContextZ80 extends Context8080 {

    /**
     * Signals a non-maskable interrupt. Any thread can call it.
     * <p>
     * Before the next instruction, the CPU calls 0066h and disables maskable interrupts until RETN.
     */
    void signalNonMaskableInterrupt();

    /**
     * Withdraws a maskable interrupt which the CPU did not accept yet. A device which holds the interrupt line only for
     * a limited time calls it at the end. Any thread can call it.
     */
    void cancelInterrupt();

    /**
     * Makes the current instruction longer by wait states. Devices or memory call it when the CPU accesses them, so only
     * the emulation thread can call it.
     * <p>
     * Listeners of passed cycles get the wait states at once, before the cycles of the instruction.
     *
     * @param cycles number of wait states
     */
    void addWaitStates(int cycles);

    /**
     * Sets a listener of cycles in which the CPU works internally. Together with reads and writes of the memory and
     * ports, a device which contends with the CPU for the memory knows what is on the address bus in each cycle.
     * <p>
     * The CPU has only one such listener; a new one replaces it.
     *
     * @param listener listener, or null to remove it
     */
    void setInternalCyclesListener(InternalCyclesListener listener);

    /**
     * Gets cycles in which the CPU does not read or write. The emulation thread calls it at the right time between
     * reads and writes of the instruction. The cycles are also part of the passed cycles of the instruction.
     */
    @FunctionalInterface
    interface InternalCyclesListener {

        /**
         * The CPU works internally.
         *
         * @param address 16-bit address which stays on the address bus
         * @param cycles  number of cycles
         */
        void internalCycles(int address, int cycles);

        /**
         * The CPU refreshed the dynamic memory. It does so in the last two cycles of each opcode fetch, or of the
         * acceptance of an interrupt; these cycles are over already.
         *
         * @param address register I in the high byte, and register R in the low byte
         */
        default void refreshed(int address) {
        }
    }
}
