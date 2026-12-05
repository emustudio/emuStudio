/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080.api;

/** Intel 8080 bus signals and manual memory access for an operator panel. */
public interface Bus8080 extends Context8080 {
    enum Signal {
        INTE, PROT, MEMR, INP, M1, OUT, HLTA, STACK, WO, INT;

        public int mask() {
            return 1 << ordinal();
        }
    }

    final class Sample {
        public final int address;
        public final int data;
        private final int signals;

        public Sample(int address, int data, int signals) {
            this.address = address;
            this.data = data;
            this.signals = signals;
        }

        public boolean isAsserted(Signal signal) {
            return (signals & signal.mask()) != 0;
        }
    }

    /** Returns the latest logical bus transfer, which is safe to sample from the UI thread. */
    Sample sample();

    void setBusCaptureEnabled(boolean enabled);

    /** Reads memory and moves the instruction pointer. Call while paused on the machine worker. */
    void examine(int address);

    /** Writes memory and moves the instruction pointer. Call while paused on the machine worker. */
    void deposit(int address, int data);

    /** Controls writes from the CPU and panel. Call while paused on the machine worker. */
    void setWriteProtected(boolean protectedMemory);
}
