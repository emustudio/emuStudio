/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.intel8255a;

import java.util.function.IntSupplier;

/**
 * 8255A register behavior used by the XT. Models the A and B latches, mode-set
 * writes, and the port A input/output selection. Port C, bit set/reset, and
 * handshake modes require additional chip behavior.
 */
public final class Ppi8255A {
    private static final int MODE_SET = 0x80;
    private static final int PORT_A_INPUT = 0x10;

    private volatile int portA;
    private volatile int portB;
    private volatile int controlWord;

    public void reset(int controlWord) {
        portA = portB = 0;
        this.controlWord = controlWord;
    }

    public int readPortA(IntSupplier input) {
        return readPortA(controlWord, portA, input);
    }

    public int portBLatch() {
        return portB;
    }

    public void writePortA(int value) {
        portA = value;
    }

    public void writePortB(int value) {
        portB = value;
    }

    public void writeControl(int value) {
        if ((value & MODE_SET) != 0) controlWord = value;
    }

    public Registers snapshot() {
        return new Registers(controlWord, portA, portB);
    }

    private static int readPortA(int controlWord, int latch, IntSupplier input) {
        return (controlWord & PORT_A_INPUT) != 0 ? input.getAsInt() : latch;
    }

    public static final class Registers {
        public final int controlWord;
        public final int portALatch;
        public final int portBLatch;

        private Registers(int controlWord, int portALatch, int portBLatch) {
            this.controlWord = controlWord;
            this.portALatch = portALatch;
            this.portBLatch = portBLatch;
        }

        public int readPortA(IntSupplier input) {
            return Ppi8255A.readPortA(controlWord, portALatch, input);
        }
    }
}
