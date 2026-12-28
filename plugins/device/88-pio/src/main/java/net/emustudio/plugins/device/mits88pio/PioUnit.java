/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * Original MITS 88-PIO board: separate Intel 8212 input and output latches, and a ready flag for each.
 * <p>
 * The CPU reads the flags from the first (even) port and writes interrupt enables there. The second port has the data.
 */
@ThreadSafe
public final class PioUnit implements DeviceContext<Byte> {
    public static final int OUTPUT_READY = 1;
    public static final int INPUT_READY = 2;

    private final int basePort;
    private final DeviceContext<Byte> peripheral = new Peripheral();
    @GuardedBy("this")
    private Runnable interrupt = () -> {
    };
    private volatile Runnable changeListener = () -> {
    };
    @GuardedBy("this")
    private int inputLatch;
    @GuardedBy("this")
    private int outputLatch;
    @GuardedBy("this")
    private int enables;
    @GuardedBy("this")
    private boolean inputReady;
    @GuardedBy("this")
    private boolean outputReady;
    @GuardedBy("this")
    private boolean interruptPending;

    public PioUnit(int basePort) {
        if (basePort < 0 || basePort > 0xFE || (basePort & 1) != 0) {
            throw new IllegalArgumentException("Base port of 88-PIO must be an even number from 00h to FEh");
        }
        this.basePort = basePort;
    }

    /**
     * Returns the side of the board which a device connects to. Reading takes the output byte and asks the CPU for
     * another one; writing strobes a byte to the input latch. Both ignore the address.
     *
     * @return device side of the board
     */
    DeviceContext<Byte> getPeripheral() {
        return peripheral;
    }

    synchronized void setInterruptHandler(Runnable interrupt) {
        this.interrupt = Objects.requireNonNull(interrupt);
    }

    /**
     * Sets a listener called after any change of the latches or flags, on the thread which made the change.
     *
     * @param listener listener
     */
    public void setChangeListener(Runnable listener) {
        changeListener = Objects.requireNonNull(listener);
    }

    @Override
    public Class<Byte> getDataType() {
        return Byte.class;
    }

    @Override
    public boolean canRead() {
        return true;
    }

    @Override
    public boolean canWrite() {
        return true;
    }

    @Override
    public synchronized Byte read(int portAddress) {
        int port = portAddress & 0xFF;
        if (port == basePort) {
            return (byte) getStatus();
        }
        if (port == basePort + 1) {
            inputReady = false;
            update();
            return (byte) inputLatch;
        }
        return (byte) 0xFF;
    }

    @Override
    public synchronized void write(int portAddress, Byte data) {
        int port = portAddress & 0xFF;
        if (port == basePort) {
            enables = data & 3;
        } else if (port == basePort + 1) {
            outputLatch = data & 0xFF;
            outputReady = false;
        }
        update();
    }

    /**
     * Strobes a byte to the input latch. It replaces the previous byte, even if the CPU did not read it.
     *
     * @param data byte
     */
    public synchronized void strobeInput(int data) {
        inputLatch = data & 0xFF;
        inputReady = true;
        update();
    }

    public synchronized void setOutputReady(boolean ready) {
        outputReady = ready;
        update();
    }

    /**
     * Returns the flags, as the CPU reads them.
     *
     * @return {@link #OUTPUT_READY} and {@link #INPUT_READY} bits
     */
    public synchronized int getStatus() {
        return (inputReady ? INPUT_READY : 0) | (outputReady ? OUTPUT_READY : 0);
    }

    public synchronized int getOutputLatch() {
        return outputLatch;
    }

    public synchronized int getInputLatch() {
        return inputLatch;
    }

    /**
     * Tells which interrupts are enabled.
     *
     * @return bits as in {@link #getStatus()}
     */
    public synchronized int getInterruptEnables() {
        return enables;
    }

    synchronized void reset() {
        inputLatch = 0;
        outputLatch = 0;
        enables = 0;
        inputReady = false;
        outputReady = false;
        update();
    }

    private synchronized byte consumeOutput() {
        outputReady = true;
        update();
        return (byte) outputLatch;
    }

    @GuardedBy("this")
    private void update() {
        boolean pending = (getStatus() & enables) != 0;
        boolean signal = pending && !interruptPending;
        interruptPending = pending;
        if (signal) {
            interrupt.run();
        }
        changeListener.run();
    }

    private final class Peripheral implements DeviceContext<Byte> {

        @Override
        public Class<Byte> getDataType() {
            return Byte.class;
        }

        @Override
        public boolean canRead() {
            return true;
        }

        @Override
        public boolean canWrite() {
            return true;
        }

        @Override
        public Byte read(int address) {
            return consumeOutput();
        }

        @Override
        public void write(int address, Byte value) {
            strobeInput(value);
        }
    }
}
