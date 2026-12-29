/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio;

import net.emustudio.plugins.device.mits88pio.api.PioContext;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;
import java.util.Optional;

/**
 * MITS 88-4PIO board with one to four Motorola 6820 chips. The board places the control register of each side at an even
 * port, and the data (or data direction) register at the next odd port.
 */
@ThreadSafe
public final class PioBoard implements PioContext {
    private final int basePort;
    private final Pia6820[] pias;
    @GuardedBy("this")
    private Peripheral peripheral;
    @GuardedBy("this")
    private Runnable interrupt = () -> {
    };
    @GuardedBy("this")
    private boolean irqPending;
    private volatile Runnable changeListener = () -> {
    };

    public PioBoard(int basePort, int piaCount) {
        if (basePort < 0 || basePort > 0xF0 || (basePort & 15) != 0) {
            throw new IllegalArgumentException("88-4PIO basePort must be aligned to 16 ports, from 00h to F0h");
        }
        if (piaCount < 1 || piaCount > 4) {
            throw new IllegalArgumentException("piaCount must be between 1 and 4");
        }
        this.basePort = basePort;
        pias = new Pia6820[piaCount];
        for (int i = 0; i < piaCount; i++) {
            final int chip = i;
            pias[i] = new Pia6820(new Pia6820.Signals() {
                @Override
                public void outputChanged(int side, int data, int mask) {
                    if (peripheral != null) {
                        peripheral.outputChanged(chip * 2 + side, data, mask);
                    }
                }

                @Override
                public void controlOutputChanged(int side, boolean high) {
                    if (peripheral != null) {
                        peripheral.controlOutputChanged(chip * 2 + side, high);
                    }
                }

                @Override
                public void interruptChanged() {
                    updateInterrupt();
                }
            });
        }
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
        int offset = (portAddress & 255) - basePort;
        if (offset < 0 || offset >= getPortCount()) {
            return (byte) 0xFF;
        }
        Pia6820 pia = pias[offset / 4];
        int side = (offset / 2) & 1;
        if ((offset & 1) == 0) {
            return (byte) pia.readControl(side);
        }
        byte data = (byte) pia.readData(side);
        changeListener.run();
        return data;
    }

    @Override
    public synchronized void write(int portAddress, Byte data) {
        int offset = (portAddress & 255) - basePort;
        if (offset < 0 || offset >= getPortCount()) {
            return;
        }
        Pia6820 pia = pias[offset / 4];
        int side = (offset / 2) & 1;
        if ((offset & 1) == 0) {
            pia.writeControl(side, data & 255);
        } else {
            pia.writeData(side, data & 255);
        }
        changeListener.run();
    }

    public int getPortCount() {
        return pias.length * 4;
    }

    @Override
    public int getChannelCount() {
        return pias.length * 2;
    }

    @Override
    public synchronized void attachPeripheral(Peripheral peripheral) {
        Objects.requireNonNull(peripheral);
        if (this.peripheral != null && this.peripheral != peripheral) {
            throw new IllegalStateException("88-4PIO already has a peripheral attached");
        }
        this.peripheral = peripheral;
        for (int channel = 0; channel < getChannelCount(); channel++) {
            peripheral.outputChanged(channel, getOutputPins(channel), getOutputMask(channel));
        }
        peripheral.reset();
        changeListener.run();
    }

    @Override
    public synchronized void detachPeripheral(Peripheral peripheral) {
        if (this.peripheral == peripheral) {
            this.peripheral = null;
            changeListener.run();
        }
    }

    @Override
    public synchronized void setInputPins(int channel, int data) {
        checkChannel(channel);
        pias[channel / 2].setInput(channel & 1, data);
        changeListener.run();
    }

    @Override
    public synchronized void setControlLine1(int channel, boolean high) {
        checkChannel(channel);
        pias[channel / 2].setC1(channel & 1, high);
        changeListener.run();
    }

    @Override
    public synchronized void setControlLine2(int channel, boolean high) {
        checkChannel(channel);
        pias[channel / 2].setC2(channel & 1, high);
        changeListener.run();
    }

    @Override
    public synchronized int getOutputPins(int channel) {
        checkChannel(channel);
        return pias[channel / 2].getOutput(channel & 1);
    }

    @Override
    public synchronized int getOutputMask(int channel) {
        checkChannel(channel);
        return pias[channel / 2].getDirection(channel & 1);
    }

    public synchronized void setInterruptHandler(Runnable interrupt) {
        this.interrupt = interrupt;
    }

    /**
     * Sets a listener called after any change of the pins, registers or the attached device, on the thread which made the
     * change.
     *
     * @param listener listener
     */
    public void setChangeListener(Runnable listener) {
        changeListener = Objects.requireNonNull(listener);
    }

    /**
     * Returns the control register as the CPU reads it. Unlike reading data, it does not clear the interrupt flags.
     *
     * @param channel channel, from 0
     * @return control register
     */
    public synchronized int getControl(int channel) {
        checkChannel(channel);
        return pias[channel / 2].readControl(channel & 1);
    }

    public synchronized int getInputPins(int channel) {
        checkChannel(channel);
        return pias[channel / 2].getInput(channel & 1);
    }

    /**
     * Returns the title of the attached device.
     *
     * @return the title, or empty if no device is attached
     */
    public synchronized Optional<String> getPeripheralTitle() {
        return Optional.ofNullable(peripheral).map(Peripheral::getTitle);
    }

    public synchronized void reset() {
        for (Pia6820 pia : pias) {
            pia.reset();
        }
        irqPending = false;
        if (peripheral != null) {
            peripheral.reset();
        }
        changeListener.run();
    }

    private void checkChannel(int channel) {
        if (channel < 0 || channel >= getChannelCount()) {
            throw new IllegalArgumentException("Invalid PIA channel");
        }
    }

    private void updateInterrupt() {
        boolean pending = false;
        for (Pia6820 pia : pias) {
            pending |= pia != null && pia.isInterruptPending();
        }
        boolean signal = pending && !irqPending;
        irqPending = pending;
        if (signal) {
            interrupt.run();
        }
    }
}
