/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086.api;

import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.cpu.CPUContext;

/**
 * CPU context of the Intel 8088 and 8086.
 * <p>
 * Physical memory is supplied through a separate memory context. I/O ports, hardware interrupt
 * acknowledge, wait states, DMA and bus timing come from a connected {@link Bus} context. Without a
 * bus context the CPU sees an open bus: ports read {@code 0xff}, writes are ignored and no
 * hardware interrupt is pending.
 */
public interface Context8086 extends CPUContext {
    /**
     * Request a maskable interrupt with a known vector.
     * <p>
     * The CPU services it at the next instruction boundary where the interrupt-enable flag is set. A request which is
     * still pending is replaced. Boards with an interrupt controller implement {@link Bus#acknowledgeInterrupt()}
     * instead. Safe to call from any thread.
     *
     * @param vector interrupt vector (0 - 255)
     * @throws IllegalArgumentException if the vector is out of range
     */
    void signalInterrupt(int vector);

    /**
     * Latch a rising edge on NMI.
     * <p>
     * The CPU services vector 2 at the next instruction boundary, regardless of the interrupt-enable
     * flag. The boundary right after {@code MOV SS} or {@code POP SS} is skipped. Edges signalled
     * before the CPU services the latch merge into one interrupt. Safe to call from any thread
     * after the CPU is initialized.
     */
    void signalNonMaskableInterrupt();

    /**
     * System side of the CPU bus: I/O ports, interrupt acknowledge, READY, bus arbitration and clocks.
     * <p>
     * The CPU calls all methods on its emulation thread. Every default implements the open bus.
     */
    interface Bus extends Context {
        /**
         * Deliver an ESC instruction and the CPU's dummy word read, if any.
         * An operand address of -1 indicates a register form.
         */
        default void escape(int opcode, int modRm, int instructionAddress, int operandAddress, int firstWord) {
        }

        /**
         * Sample TEST during a CPU WAIT. True means the CPU must keep waiting.
         */
        default boolean isTestActive() {
            return false;
        }

        /**
         * Sample one I/O byte at the end of T3 or the last READY wait state, before T4.
         * <p>
         * A word {@code IN} reads {@code port} (low byte) and then {@code (port + 1) & 0xffff}
         * (high byte).
         *
         * @param port unsigned 16-bit I/O address
         * @return byte value (only the low 8 bits are used), {@code 0xff} for an unmapped port
         */
        default int readPort(int port) {
            return 0xff;
        }

        /**
         * Write one I/O byte at the end of T3 or the last READY wait state, before T4.
         * <p>
         * A word {@code OUT} writes the low byte to {@code port} and then the high byte to
         * {@code (port + 1) & 0xffff}.
         *
         * @param port  unsigned 16-bit I/O address
         * @param value unsigned byte
         */
        default void writePort(int port, int value) {
        }

        /**
         * Fixed wait states inserted before sampling READY for each I/O bus transfer.
         * A word I/O instruction on the 8088 performs two transfers.
         *
         * @return nonnegative number of CPU clocks
         */
        default int ioWaitStates() {
            return 0;
        }

        /**
         * Wait states inserted before sampling READY for a data transfer of one memory bus cycle, which starts now.
         * Instruction fetches do not use it.
         *
         * @param address 20-bit physical address
         * @return nonnegative number of CPU clocks
         */
        default int memoryWaitStates(int address) {
            return 0;
        }

        /**
         * Run the interrupt acknowledge cycle for one pending maskable interrupt (INTR/INTA).
         * <p>
         * Called at an instruction boundary only when IF is set, the boundary is not in an interrupt
         * shadow, and no vector was supplied by {@link Context8086#signalInterrupt(int)}.
         * Returning a vector consumes the request.
         *
         * @return interrupt vector 0-255, or {@code -1} when no interrupt is pending
         */
        default int acknowledgeInterrupt() {
            return -1;
        }

        /**
         * Sample READY at the end of T3, or at the end of a wait state, of a memory, I/O or
         * prefetch bus cycle. Each {@code false} inserts one wait state (one clock reported
         * through {@link #advance(int)}) and READY is sampled again.
         *
         * @return true when the transfer can proceed to T4
         */
        default boolean isReady() {
            return true;
        }

        /**
         * Check whether another bus master (for example DMA) requests or already holds the bus.
         * <p>
         * The CPU samples this before each bus transfer and while halted. It does not grant the
         * bus while a {@code LOCK} prefix or a memory {@code XCHG} is active.
         *
         * @return true when an external master needs the bus for the next clock
         */
        default boolean isBusRequested() {
            return false;
        }

        /**
         * Grant the bus to the external master for one clock.
         * <p>
         * The CPU calls this instead of {@link #advance(int)} for that clock, so the implementation
         * must run the master's transfer and also advance other hardware by one clock.
         * The default only advances hardware.
         */
        default void grantBusCycle() {
            advance(1);
        }

        /**
         * Advance attached hardware (timers, video, DMA, ...) by elapsed CPU clocks, including
         * wait states and clocks spent halted. A halted CPU that no interrupt can wake (IF clear,
         * no NMI or trap pending) stops instead.
         *
         * @param cycles elapsed CPU clocks, positive
         */
        default void advance(int cycles) {
        }
    }
}
