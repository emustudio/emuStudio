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

    // Port C pins used by each strobed port: STB, IBF, ACK, OBF, INTR.
    private final Port a = new Port(0x10, 0x20, 0x40, 0x80, 0x08);
    private final Port b = new Port(0x04, 0x02, 0x04, 0x02, 0x01);
    private int controlWord;
    private int cInputs = BYTE_MASK;
    private int cLatch;
    private int interruptEnables;
    // Port C pin layout selected by the control word.
    private int handshakeInputs;
    private int handshakeOutputs;
    private int freeOutputs;
    private int directOutputs;

    public Ppi8255A() {
        reset();
    }

    /**
     * Reset the chip to Mode 0 with all pins configured as inputs.
     */
    public synchronized void reset() {
        a.inputLatch = b.inputLatch = 0;
        setMode(RESET_CONTROL);
    }

    /**
     * Read a CPU register. The write-only control register returns open bus.
     */
    public synchronized int read(int register) {
        switch (register) {
            case PORT_A:
                return a.read();
            case PORT_B:
                return b.read();
            case PORT_C:
                return portC(cInputs);
            default:
                return BYTE_MASK;
        }
    }

    /**
     * Write a CPU register. A control write selects modes or sets/resets one port C bit.
     */
    public synchronized void write(int register, int value) {
        int data = value & BYTE_MASK;
        switch (register) {
            case PORT_A:
                a.write(data, cInputs);
                break;
            case PORT_B:
                b.write(data, cInputs);
                break;
            case PORT_C:
                cLatch = (cLatch & ~directOutputs) | (data & directOutputs);
                break;
            case CONTROL:
                if ((data & 0x80) != 0) setMode(data);
                else setOrResetBit(data);
                break;
            default:
                break;
        }
    }

    /**
     * Drive the external pins of a port. Changes on C clock the active-low handshake inputs.
     */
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
                a.clock(cInputs, levels);
                b.clock(cInputs, levels);
                cInputs = levels;
                break;
            default:
                break;
        }
    }

    /**
     * Return a mask of the pins driven by the chip, including any handshake outputs.
     */
    public synchronized int outputMask(int port) {
        switch (port) {
            case PORT_A:
                return a.outputMask(cInputs);
            case PORT_B:
                return b.outputMask(cInputs);
            case PORT_C:
                return freeOutputs | handshakeOutputs;
            default:
                return 0;
        }
    }

    /**
     * Return the driven high bits. Undriven pins have no bits set in this value.
     */
    public synchronized int outputPins(int port) {
        switch (port) {
            case PORT_A:
                return a.outputLatch & a.outputMask(cInputs);
            case PORT_B:
                return b.outputLatch & b.outputMask(cInputs);
            case PORT_C:
                return cOutputs();
            default:
                return 0;
        }
    }

    /**
     * Inspect a register for the given external pin levels, without clocking pins or acknowledging handshakes.
     */
    public synchronized int peek(int register, int levels) {
        switch (register) {
            case PORT_A:
                return a.peek(levels);
            case PORT_B:
                return b.peek(levels);
            case PORT_C:
                return portC(levels);
            default:
                return BYTE_MASK;
        }
    }

    /**
     * Return the last value latched for output, whether or not the chip currently drives the pins.
     */
    public synchronized int outputLatch(int port) {
        switch (port) {
            case PORT_A:
                return a.outputLatch;
            case PORT_B:
                return b.outputLatch;
            case PORT_C:
                return cLatch;
            default:
                return 0;
        }
    }

    public synchronized int controlWord() {
        return controlWord;
    }

    private void setMode(int value) {
        int modeA = Math.min(2, (value >>> 5) & 3);
        boolean bidirectional = modeA == 2;
        boolean aInput = (value & 0x10) != 0;
        boolean upperInput = (value & 0x08) != 0;
        boolean bStrobed = (value & 0x04) != 0;
        boolean bInput = (value & 0x02) != 0;
        boolean lowerInput = (value & 0x01) != 0;

        controlWord = value;
        interruptEnables = cLatch = 0;
        a.configure(bidirectional || (modeA == 1 && aInput), bidirectional || (modeA == 1 && !aInput),
                bidirectional || !aInput);
        b.configure(bStrobed && bInput, bStrobed && !bInput, !bInput);
        if (bStrobed) b.inputLatch = 0;

        handshakeInputs = a.handshakeInputs() | b.handshakeInputs();
        handshakeOutputs = a.handshakeOutputs() | b.handshakeOutputs();
        // When group B borrows PC0–2 for handshaking, group A controls free PC3.
        int upper = bStrobed ? 0xf8 : 0xf0;
        int lower = bStrobed ? 0 : 0x0f;
        int outputs = (upperInput ? 0 : upper) | (lowerInput ? 0 : lower);
        freeOutputs = outputs & ~(handshakeInputs | handshakeOutputs);
        // Free outputs in a strobed group are written with bit set/reset only.
        directOutputs = freeOutputs & ((modeA == 0 ? upper : 0) | lower);
    }

    private void setOrResetBit(int value) {
        int bit = 1 << ((value >>> 1) & 7);
        int high = (value & 1) == 0 ? 0 : bit;
        if ((bit & handshakeInputs) != 0) interruptEnables = (interruptEnables & ~bit) | high;
        else if ((bit & freeOutputs) != 0) cLatch = (cLatch & ~bit) | high;
    }

    private int portC(int levels) {
        int inputs = levels & BYTE_MASK & ~(freeOutputs | handshakeOutputs | handshakeInputs);
        return cOutputs() | (interruptEnables & handshakeInputs) | inputs;
    }

    private int cOutputs() {
        return (cLatch & freeOutputs) | a.status(cInputs, interruptEnables) | b.status(cInputs, interruptEnables);
    }

    /**
     * Port A or B with its port C handshake pins. Port B shares one pin for STB/ACK and for IBF/OBF.
     */
    private static final class Port {
        private final int stb, ibf, ack, obf, intr;
        private boolean strobedInput, strobedOutput, output;
        private int inputs = BYTE_MASK;
        private int inputLatch, outputLatch;
        private boolean inputFull, outputFull;

        private Port(int stb, int ibf, int ack, int obf, int intr) {
            this.stb = stb;
            this.ibf = ibf;
            this.ack = ack;
            this.obf = obf;
            this.intr = intr;
        }

        private void configure(boolean strobedInput, boolean strobedOutput, boolean output) {
            this.strobedInput = strobedInput;
            this.strobedOutput = strobedOutput;
            this.output = output;
            outputLatch = 0;
            inputFull = outputFull = false;
        }

        private int handshakeInputs() {
            return (strobedInput ? stb : 0) | (strobedOutput ? ack : 0);
        }

        private int handshakeOutputs() {
            int buffers = (strobedInput ? ibf : 0) | (strobedOutput ? obf : 0);
            return buffers == 0 ? 0 : buffers | intr;
        }

        private int peek(int levels) {
            if (strobedInput) return inputLatch;
            return output ? outputLatch : levels & BYTE_MASK;
        }

        private int read() {
            int value = peek(inputs);
            if (strobedInput) inputFull = false;
            return value;
        }

        private void write(int data, int cInputs) {
            if (!output) return;
            outputLatch = data;
            if (strobedOutput) outputFull = (cInputs & ack) != 0;
        }

        private int outputMask(int cInputs) {
            // A bidirectional port drives its pins only while ACK is low.
            if (strobedInput && strobedOutput) return (cInputs & ack) == 0 ? BYTE_MASK : 0;
            return output ? BYTE_MASK : 0;
        }

        private void clock(int previous, int levels) {
            if (strobedInput && ((previous ^ levels) & stb) != 0) {
                inputLatch = inputs;
                if ((levels & stb) == 0) inputFull = true;
            }
            if (strobedOutput && (levels & ack) == 0) outputFull = false;
        }

        private int status(int cInputs, int interruptEnables) {
            boolean inputReady = strobedInput && inputFull;
            boolean outputReady = strobedOutput && !outputFull;
            int pins = (inputReady ? ibf : 0) | (outputReady ? obf : 0);
            int requests = (inputReady ? stb : 0) | (outputReady ? ack : 0);
            return (requests & interruptEnables & cInputs) == 0 ? pins : pins | intr;
        }
    }
}
