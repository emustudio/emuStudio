/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.i8086.api;

import net.emustudio.emulib.plugin.cpu.CPUContext;

/** CPU context for the 8088 and 8086. Physical memory is supplied through a separate memory context. */
public interface Context8086 extends CPUContext {
    /**
     * Latch a rising edge on NMI. The CPU services vector 2 at the next eligible instruction boundary,
     * independently of the interrupt-enable flag.
     */
    void signalNonMaskableInterrupt();

    /**
     * Attach a motherboard or I/O bus before CPU execution begins.
     * @param bus attached system
     * @throws IllegalStateException if another bus is attached
     */
    void attachBus(Bus bus);

    /**
     * Detach the supplied bus after CPU execution has stopped.
     * @param bus attached system to remove
     */
    void detachBus(Bus bus);

    /** I/O, interrupt acknowledge, and bus timing signals for the attached system. */
    interface Bus {
        /**
         * Read an I/O byte at the end of a bus transfer.
         * @param port unsigned 16-bit I/O address
         * @return unsigned byte, or {@code 0xff} for an unmapped port
         */
        default int readPort(int port) { return 0xff; }

        /**
         * Write an I/O byte at the end of a bus transfer.
         * @param port unsigned 16-bit I/O address
         * @param value unsigned byte
         */
        default void writePort(int port, int value) { }

        /**
         * Acknowledge one pending hardware interrupt.
         * @return vector, or {@code -1} when no interrupt is pending
         */
        default int acknowledgeInterrupt() { return -1; }

        /**
         * Sample READY at the end of T3 or a wait state of a CPU bus cycle.
         * @return true when the current transfer can proceed to T4
         */
        default boolean isReady() { return true; }

        /**
         * Check whether another bus master requests or already holds the bus.
         * The CPU samples the request between transfers and defers granting it while LOCK is active.
         * @return true when an external master needs the bus
         */
        default boolean isBusRequested() { return false; }

        /**
         * Grant the bus to the external master for one clock. Implementations advance other hardware
         * for the same clock, so the CPU calls this in place of {@link #advance(int)}.
         */
        default void grantBusCycle() { advance(1); }

        /**
         * Advance attached hardware, including while the CPU is halted with interrupts enabled.
         * @param cycles elapsed CPU clocks
         */
        default void advance(int cycles) { }
    }
}
