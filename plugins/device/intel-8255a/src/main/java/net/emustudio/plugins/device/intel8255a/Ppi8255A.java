/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.intel8255a;

/**
 * Intel 8255A register and pin model. Register numbers are the chip's A1/A0
 * selections. CPU reads and writes represent complete bus cycles. Peripherals
 * drive input pins separately and can observe the chip's driven pins after each change.
 */
public final class Ppi8255A {
    public static final int PORT_A = 0;
    public static final int PORT_B = 1;
    public static final int PORT_C = 2;
    public static final int CONTROL = 3;

    private static final int BYTE_MASK = 0xff;
    private static final int RESET_CONTROL = 0x9b;
    private static final int MODE_SET = 0x80;
    private static final int A_INPUT = 0x10;
    private static final int C_UPPER_INPUT = 0x08;
    private static final int B_STROBED = 0x04;
    private static final int B_INPUT = 0x02;
    private static final int C_LOWER_INPUT = 0x01;

    private static final int A_ACK = 0x40;
    private static final int A_STROBE = 0x10;
    private static final int A_OUTPUT_EMPTY = 0x80;
    private static final int A_INPUT_FULL = 0x20;
    private static final int A_INTERRUPT = 0x08;
    private static final int B_ACK_OR_STROBE = 0x04;
    private static final int B_BUFFER_STATUS = 0x02;
    private static final int B_INTERRUPT = 0x01;

    private final DataPort a = new DataPort();
    private final DataPort b = new DataPort();
    private int cInputs = BYTE_MASK;
    private int cLatch;
    private int controlWord = RESET_CONTROL;
    private int interruptEnables;

    /** Reset the chip to Mode 0 with all pins configured as inputs. */
    public synchronized void reset() {
        a.inputLatch = b.inputLatch = 0;
        setMode(RESET_CONTROL);
    }

    /** Read a CPU register. The write-only control register returns open bus. */
    public synchronized int read(int register) {
        switch (register) {
            case PORT_A:
                int portA = peek(PORT_A, a.inputs);
                if (aStrobedInput()) a.inputFull = false;
                return portA;
            case PORT_B:
                int portB = peek(PORT_B, b.inputs);
                if (bStrobed() && isSet(B_INPUT)) b.inputFull = false;
                return portB;
            case PORT_C:
                return peek(PORT_C, cInputs);
            default:
                return BYTE_MASK;
        }
    }

    /** Inspect a register with the supplied external levels, without clocking any pins. */
    public synchronized int peek(int register, int inputs) {
        switch (register) {
            case PORT_A:
                if (aStrobedInput()) return a.inputLatch;
                return isSet(A_INPUT) ? inputs & BYTE_MASK : a.outputLatch;
            case PORT_B:
                if (!isSet(B_INPUT)) return b.outputLatch;
                return bStrobed() ? b.inputLatch : inputs & BYTE_MASK;
            case PORT_C:
                int handshakeInputs = cHandshakeInputs();
                int handshakeOutputs = cHandshakeOutputs();
                int generalOutputs = cGeneralOutputMask(handshakeInputs | handshakeOutputs);
                int inputsMask = BYTE_MASK & ~(generalOutputs | handshakeOutputs | handshakeInputs);
                return cOutputs(generalOutputs) | (interruptEnables & handshakeInputs) | (inputs & inputsMask);
            default:
                return BYTE_MASK;
        }
    }

    /** Write a CPU register. A control write selects modes or sets/resets one port C bit. */
    public synchronized void write(int register, int value) {
        int data = value & BYTE_MASK;
        switch (register) {
            case PORT_A:
                if (modeA() == 2 || !isSet(A_INPUT)) a.outputLatch = data;
                if (aStrobedOutput()) a.outputFull = (cInputs & A_ACK) != 0;
                break;
            case PORT_B:
                if (!isSet(B_INPUT)) {
                    b.outputLatch = data;
                    if (bStrobed()) b.outputFull = (cInputs & B_ACK_OR_STROBE) != 0;
                }
                break;
            case PORT_C:
                // Free outputs in a strobed group are written with bit set/reset.
                int mode0Pins = (modeA() == 0 ? cUpperGroup() : 0) | (bStrobed() ? 0 : 0x0f);
                int writable = cGeneralOutputMask() & mode0Pins;
                cLatch = (cLatch & ~writable) | (data & writable);
                break;
            case CONTROL:
                if ((data & MODE_SET) != 0) setMode(data);
                else setOrResetBit(data);
                break;
            default:
                break;
        }
    }

    /** Drive the external pins of a port. Changes on C clock the active-low handshake inputs. */
    public synchronized void setInputPins(int port, int value) {
        int levels = value & BYTE_MASK;
        switch (port) {
            case PORT_A:
                a.inputs = levels;
                break;
            case PORT_B:
                b.inputs = levels;
                break;
            case PORT_C:
                updateHandshakePins(levels);
                cInputs = levels;
                break;
            default:
                break;
        }
    }

    /** Return a mask of the pins driven by the chip, including any handshake outputs. */
    public synchronized int outputMask(int port) {
        switch (port) {
            case PORT_A:
                if (modeA() == 2) return (cInputs & A_ACK) == 0 ? BYTE_MASK : 0;
                return isSet(A_INPUT) ? 0 : BYTE_MASK;
            case PORT_B:
                return isSet(B_INPUT) ? 0 : BYTE_MASK;
            case PORT_C:
                return cOutputMask();
            default:
                return 0;
        }
    }

    /** Return the driven high bits. Undriven pins have no bits set in this value. */
    public synchronized int outputPins(int port) {
        switch (port) {
            case PORT_A:
                return a.outputLatch & outputMask(PORT_A);
            case PORT_B:
                return b.outputLatch & outputMask(PORT_B);
            case PORT_C:
                return cOutputs(cGeneralOutputMask());
            default:
                return 0;
        }
    }

    /** Capture the register values and output latches without acknowledging any handshake. */
    public synchronized Snapshot snapshot() {
        return snapshot(a.inputs, b.inputs, cInputs);
    }

    /** Capture the registers using the board's current external pin levels. */
    public synchronized Snapshot snapshot(int inputA, int inputB, int inputC) {
        return new Snapshot(peek(PORT_A, inputA), peek(PORT_B, inputB), peek(PORT_C, inputC),
                a.outputLatch, b.outputLatch, cLatch, controlWord);
    }

    public synchronized int controlWord() {
        return controlWord;
    }

    private void setMode(int value) {
        controlWord = value;
        interruptEnables = cLatch = 0;
        a.clearOutputsAndFlags();
        b.clearOutputsAndFlags();
        if (bStrobed()) b.inputLatch = 0;
    }

    private void setOrResetBit(int value) {
        int bit = 1 << ((value >>> 1) & 7);
        int high = (value & 1) == 0 ? 0 : bit;
        if ((bit & cHandshakeInputs()) != 0) {
            interruptEnables = (interruptEnables & ~bit) | high;
        } else if ((bit & cGeneralOutputMask()) != 0) {
            cLatch = (cLatch & ~bit) | high;
        }
    }

    private void updateHandshakePins(int levels) {
        if (aStrobedInput()) latchInput(a, A_STROBE, levels);
        if (aStrobedOutput() && (levels & A_ACK) == 0) a.outputFull = false;
        if (bStrobed()) {
            if (isSet(B_INPUT)) latchInput(b, B_ACK_OR_STROBE, levels);
            else if ((levels & B_ACK_OR_STROBE) == 0) b.outputFull = false;
        }
    }

    private void latchInput(DataPort port, int strobe, int levels) {
        if (((cInputs ^ levels) & strobe) == 0) return;
        port.inputLatch = port.inputs;
        if ((levels & strobe) == 0) port.inputFull = true;
    }

    private int cOutputs(int generalOutputs) {
        int result = cLatch & generalOutputs;
        if (aStrobedInput() && a.inputFull) result |= A_INPUT_FULL;
        if (aStrobedOutput() && !a.outputFull) result |= A_OUTPUT_EMPTY;
        if ((aStrobedInput() && interruptRequested(a.inputFull, A_STROBE))
                || (aStrobedOutput() && interruptRequested(!a.outputFull, A_ACK))) {
            result |= A_INTERRUPT;
        }
        if (bStrobed()) {
            boolean ready = isSet(B_INPUT) ? b.inputFull : !b.outputFull;
            if (ready) result |= B_BUFFER_STATUS;
            if (interruptRequested(ready, B_ACK_OR_STROBE)) result |= B_INTERRUPT;
        }
        return result;
    }

    private boolean interruptRequested(boolean ready, int handshakePin) {
        return ready && (interruptEnables & cInputs & handshakePin) != 0;
    }

    private int cOutputMask() {
        int handshakeOutputs = cHandshakeOutputs();
        return cGeneralOutputMask(cHandshakeInputs() | handshakeOutputs) | handshakeOutputs;
    }

    private int cGeneralOutputMask() {
        return cGeneralOutputMask(cHandshakeInputs() | cHandshakeOutputs());
    }

    private int cGeneralOutputMask(int handshakePins) {
        int upper = isSet(C_UPPER_INPUT) ? 0 : cUpperGroup();
        int lower = isSet(C_LOWER_INPUT) || bStrobed() ? 0 : 0x0f;
        return (upper | lower) & ~handshakePins;
    }

    private int cUpperGroup() {
        // When group B borrows PC0–2 for handshaking, group A controls free PC3.
        return bStrobed() ? 0xf8 : 0xf0;
    }

    private int cHandshakeInputs() {
        int input = aStrobedInput() ? A_STROBE : 0;
        int output = aStrobedOutput() ? A_ACK : 0;
        return input | output | (bStrobed() ? B_ACK_OR_STROBE : 0);
    }

    private int cHandshakeOutputs() {
        int input = aStrobedInput() ? A_INPUT_FULL : 0;
        int output = aStrobedOutput() ? A_OUTPUT_EMPTY : 0;
        int interrupt = modeA() != 0 ? A_INTERRUPT : 0;
        return input | output | interrupt | (bStrobed() ? B_BUFFER_STATUS | B_INTERRUPT : 0);
    }

    private int modeA() {
        return Math.min(2, (controlWord >>> 5) & 3);
    }

    private boolean bStrobed() {
        return isSet(B_STROBED);
    }

    private boolean aStrobedInput() {
        return modeA() == 2 || (modeA() == 1 && isSet(A_INPUT));
    }

    private boolean aStrobedOutput() {
        return modeA() == 2 || (modeA() == 1 && !isSet(A_INPUT));
    }

    private boolean isSet(int mask) {
        return (controlWord & mask) != 0;
    }

    public static final class Snapshot {
        public final int portA, portB, portC;
        public final int portALatch, portBLatch, portCLatch;
        public final int controlWord;

        private Snapshot(int portA, int portB, int portC, int portALatch, int portBLatch, int portCLatch,
                         int controlWord) {
            this.portA = portA;
            this.portB = portB;
            this.portC = portC;
            this.portALatch = portALatch;
            this.portBLatch = portBLatch;
            this.portCLatch = portCLatch;
            this.controlWord = controlWord;
        }
    }

    private static final class DataPort {
        private int inputs = BYTE_MASK;
        private int inputLatch;
        private int outputLatch;
        private boolean inputFull;
        private boolean outputFull;

        private void clearOutputsAndFlags() {
            outputLatch = 0;
            inputFull = outputFull = false;
        }
    }
}
