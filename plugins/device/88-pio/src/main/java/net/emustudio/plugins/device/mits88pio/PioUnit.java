/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio;

import net.emustudio.emulib.plugin.device.DeviceContext;

/**
 * Original 88-PIO: separate Intel 8212 input/output latches and two handshake flags.
 */
public final class PioUnit implements DeviceContext<Integer, Integer> {
    private final DeviceContext<Byte, Byte> peripheral = new DeviceContext<Byte, Byte>() {
        @Override
        public Byte readData(int address) {
            return consumeOutput();
        }

        @Override
        public void writeData(int address, Byte value) {
            strobeInput(value);
        }

        @Override
        public Class<Byte> getReadType() {
            return Byte.class;
        }

        @Override
        public Class<Byte> getWriteType() {
            return Byte.class;
        }

        @Override
        public String getName() {
            return PioUnit.this.getName();
        }
    };
    private final int basePort;
    private Runnable interrupt = () -> {
    };
    private int inputLatch;
    private int outputLatch;
    private int enables;
    private boolean inputReady;
    private boolean outputReady;
    private boolean interruptPending;
    public PioUnit(int basePort) {
        if (basePort < 0 || basePort > 254 || (basePort & 1) != 0) {
            throw new IllegalArgumentException("88-PIO basePort must be an even address from 00h to FEh");
        }
        this.basePort = basePort;
    }

    @Override
    public Class<Integer> getReadType() {
        return Integer.class;
    }

    @Override
    public Class<Integer> getWriteType() {
        return Integer.class;
    }

    DeviceContext<Byte, Byte> peripheral() {
        return peripheral;
    }

    public synchronized void setInterruptHandler(Runnable interrupt) {
        this.interrupt = interrupt;
        updateInterrupt();
    }

    @Override
    public synchronized Integer readData(int portAddress) {
        int port = portAddress & 0xFF;
        if (port == basePort) {
            return (inputReady ? 2 : 0) | (outputReady ? 1 : 0);
        }
        if (port == basePort + 1) {
            inputReady = false;
            updateInterrupt();
            return inputLatch;
        }
        return 0xFF;
    }

    @Override
    public synchronized void writeData(int portAddress, Integer data) {
        int port = portAddress & 0xFF;
        if (port == basePort) {
            enables = data & 3;
        } else if (port == basePort + 1) {
            outputLatch = data & 0xFF;
            outputReady = false;
        }
        updateInterrupt();
    }

    /**
     * Peripheral consumes output and requests another byte.
     */
    private synchronized byte consumeOutput() {
        outputReady = true;
        updateInterrupt();
        return (byte) outputLatch;
    }

    /**
     * Peripheral strobes one byte into the input latch; there is no input queue.
     */
    public synchronized void strobeInput(int data) {
        inputLatch = data & 0xFF;
        inputReady = true;
        updateInterrupt();
    }

    public synchronized void setOutputReady(boolean ready) {
        outputReady = ready;
        updateInterrupt();
    }

    public synchronized int getOutputLatch() {
        return outputLatch;
    }

    public synchronized int getInputLatch() {
        return inputLatch;
    }

    public synchronized int getEnables() {
        return enables;
    }

    public synchronized void reset() {
        inputLatch = 0;
        outputLatch = 0;
        enables = 0;
        inputReady = false;
        outputReady = false;
        interruptPending = false;
    }

    private void updateInterrupt() {
        boolean pending = (inputReady && (enables & 2) != 0) || (outputReady && (enables & 1) != 0);
        boolean signal = pending && !interruptPending;
        interruptPending = pending;
        if (signal) {
            interrupt.run();
        }
    }

    @Override
    public String getName() {
        return "MITS 88-PIO";
    }
}
