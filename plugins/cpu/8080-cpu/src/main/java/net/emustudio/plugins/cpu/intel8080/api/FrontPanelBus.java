/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080.api;

import net.emustudio.emulib.plugin.Context;
import net.jcip.annotations.Immutable;
import net.jcip.annotations.ThreadSafe;

/**
 * Wires between the Intel 8080 CPU board and a front panel. The panel shows what is on the bus, and it can read and write
 * memory while the CPU is stopped.
 * <p>
 * The Zilog Z80 CPU does not provide this context.
 */
@ThreadSafe
public interface FrontPanelBus extends Context {

    /**
     * Turns capturing of bus transfers on or off; at first, it is off. The CPU is a bit slower when it is on, so the panel
     * should turn it off when nobody can see it.
     *
     * @param captured true if {@link #sample()} should follow the CPU
     */
    void setCaptured(boolean captured);

    /**
     * Returns the latest transfer on the bus.
     * <p>
     * The {@link Signal#INT} signal is active also if an interrupt was accepted since the previous call. The CPU does many
     * other transfers in the meantime, so the panel would almost never see it.
     *
     * @return address, data and signals
     */
    Sample sample();

    /**
     * Reads a byte of memory to the bus, and sets the program counter to its address.
     *
     * @param address memory address; only the low 16 bits are used
     * @throws IllegalStateException if the CPU is running
     */
    void examine(int address);

    /**
     * Moves the program counter to the next address, and reads the byte there.
     *
     * @throws IllegalStateException if the CPU is running
     */
    void examineNext();

    /**
     * Writes a byte to memory at the program counter.
     *
     * @param data the byte
     * @throws IllegalStateException if the CPU is running, or if the memory is protected
     */
    void deposit(byte data);

    /**
     * Moves the program counter to the next address, and writes a byte there.
     *
     * @param data the byte
     * @throws IllegalStateException if the CPU is running, or if the memory is protected
     */
    void depositNext(byte data);

    /**
     * Protects the whole memory from writes of the CPU and of the panel. The real panel protects only the memory board
     * with the examined address.
     *
     * @param writeProtected true if writes should be ignored
     * @throws IllegalStateException if the CPU is running
     */
    void setWriteProtected(boolean writeProtected);

    /**
     * Status signals which the panel shows.
     */
    enum Signal {
        /**
         * Interrupts are enabled
         */
        INTE,
        /**
         * Memory is protected
         */
        PROT,
        /**
         * Memory is read
         */
        MEMR,
        /**
         * Input from a port
         */
        INP,
        /**
         * The first byte of an instruction is read
         */
        M1,
        /**
         * Output to a port
         */
        OUT,
        /**
         * The CPU is halted
         */
        HLTA,
        /**
         * The address is from the stack pointer
         */
        STACK,
        /**
         * Memory or a port is written. The lamp of the real panel is inverted, it is off then.
         */
        WO,
        /**
         * An interrupt is accepted
         */
        INT;

        public int mask() {
            return 1 << ordinal();
        }
    }

    /**
     * One transfer on the bus.
     */
    @Immutable
    final class Sample {
        private final int address;
        private final int data;
        private final int signals;

        /**
         * @param address address, 16 bits
         * @param data    data, 8 bits
         * @param signals masks of active signals
         */
        public Sample(int address, int data, int signals) {
            this.address = address;
            this.data = data;
            this.signals = signals;
        }

        public int getAddress() {
            return address;
        }

        public int getData() {
            return data;
        }

        public boolean isActive(Signal signal) {
            return (signals & signal.mask()) != 0;
        }
    }
}
