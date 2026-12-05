/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.i8086.api;

import net.emustudio.emulib.plugin.cpu.CPUContext;

/** CPU context for the 8088 and 8086. Physical memory is supplied through a separate memory context. */
public interface Context8086 extends CPUContext {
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

    /** I/O, interrupt acknowledge, and clock input for the attached system. */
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
         * Advance attached hardware, including while the CPU is halted with interrupts enabled.
         * @param cycles elapsed CPU clocks
         */
        default void advance(int cycles) { }
    }
}
