/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.mits88sio;

import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * Receiver and transmitter of the board.
 * <p>
 * The board pulls input from the attached terminal: it asks the terminal for a byte when the CPU reads the status or
 * the data and no received byte waits, and periodically while input interrupts are enabled. The terminal answers
 * {@value #TERMINAL_READY} on the address {@value #TERMINAL_STATUS} if a byte is ready at the address
 * {@value #TERMINAL_DATA}. A received byte waits in the board until the CPU reads it.
 * <p>
 * Interrupts are signalled as {@code RST n} instructions. An input interrupt is signalled when a byte is received, an
 * output interrupt after a byte is sent.
 */
@ThreadSafe
public class UART implements PassedCyclesListener {
    public static final int INPUT_DEVICE_READY = 0x01;
    public static final int TRANSMITTER_EMPTY = 0x02;
    public static final int DATA_AVAILABLE = 0x20;

    static final int TERMINAL_DATA = 0;
    static final int TERMINAL_STATUS = 1;
    static final int TERMINAL_READY = 1;
    static final long INTERRUPT_POLL_CYCLES = 100;

    private final Context8080 cpu;
    private final DeviceContext<Byte> terminal; // null if no terminal is attached
    private final SioSettings settings;
    private volatile Runnable changeListener = () -> {
    };

    @GuardedBy("this")
    private boolean received;
    @GuardedBy("this")
    private byte receivedData;
    @GuardedBy("this")
    private boolean inputInterruptEnabled;
    @GuardedBy("this")
    private boolean outputInterruptEnabled;
    private long cyclesToPoll = INTERRUPT_POLL_CYCLES; // emulation thread only

    /**
     * Creates the UART.
     *
     * @param cpu      CPU which receives interrupts
     * @param terminal attached terminal, or null
     * @param settings settings of the board
     */
    public UART(Context8080 cpu, DeviceContext<Byte> terminal, SioSettings settings) {
        this.cpu = Objects.requireNonNull(cpu);
        this.terminal = terminal;
        this.settings = Objects.requireNonNull(settings);
    }

    /**
     * Sets the listener which is called after the status or the received byte changed.
     *
     * @param listener the listener
     */
    public void setChangeListener(Runnable listener) {
        changeListener = Objects.requireNonNull(listener);
    }

    public boolean isTerminalAttached() {
        return terminal != null;
    }

    /**
     * Clears the received byte and disables interrupts.
     */
    public void reset() {
        synchronized (this) {
            received = false;
            inputInterruptEnabled = false;
            outputInterruptEnabled = false;
        }
        changeListener.run();
    }

    /**
     * Discards the received byte.
     */
    public void clearReceived() {
        synchronized (this) {
            received = false;
        }
        changeListener.run();
    }

    /**
     * Reads the status register. It can receive a byte from the terminal.
     *
     * @return status
     */
    public byte readStatus() {
        boolean changed;
        byte status;
        synchronized (this) {
            changed = receive();
            status = getStatus();
        }
        if (changed) {
            changeListener.run();
        }
        return status;
    }

    /**
     * Returns the status register without receiving a byte.
     *
     * @return status
     */
    public synchronized byte getStatus() {
        return (byte) (received ? (TRANSMITTER_EMPTY | DATA_AVAILABLE | INPUT_DEVICE_READY) : TRANSMITTER_EMPTY);
    }

    /**
     * Returns the received byte which waits for the CPU.
     *
     * @return the byte, or -1 if there is none
     */
    public synchronized int getReceivedData() {
        return received ? (receivedData & 0xFF) : -1;
    }

    public synchronized boolean isInputInterruptEnabled() {
        return inputInterruptEnabled;
    }

    public synchronized boolean isOutputInterruptEnabled() {
        return outputInterruptEnabled;
    }

    /**
     * Reads the received byte. If none waits, the terminal is asked for one.
     *
     * @return the byte, or 0 if there is none
     */
    public byte readData() {
        byte data = 0;
        synchronized (this) {
            receive();
            if (received) {
                received = false;
                data = receivedData;
            }
        }
        changeListener.run();
        return data;
    }

    /**
     * Sends a byte to the terminal.
     *
     * @param data the byte
     */
    public void writeData(byte data) {
        if (terminal != null) {
            terminal.write(TERMINAL_DATA, data);
        }
        boolean signal;
        synchronized (this) {
            signal = outputInterruptEnabled;
        }
        if (signal && settings.isInterruptsSupported()) {
            cpu.signalInterrupt(rst(settings.getOutputInterruptVector()));
        }
    }

    /**
     * Writes the control register.
     * <p>
     * The 88-2SIO decodes the 6850 ACIA bits: bit 7 enables input interrupts, bits 6-5 = 01 enable output interrupts
     * and bits 1-0 = 11 are a master reset, which disables both. Because the transmitter is always empty, enabling
     * output interrupts signals one at once. Otherwise bit 0 enables input interrupts and bit 1 output interrupts.
     *
     * @param control the value
     */
    public void writeControl(byte control) {
        boolean signalOutput = false;
        synchronized (this) {
            if (settings.uses2SioControlRegister()) {
                boolean masterReset = (control & 0x03) == 0x03;
                boolean wasOutputEnabled = outputInterruptEnabled;
                inputInterruptEnabled = !masterReset && (control & 0x80) != 0;
                outputInterruptEnabled = !masterReset && (control & 0x60) == 0x20;
                signalOutput = !wasOutputEnabled && outputInterruptEnabled;
            } else {
                inputInterruptEnabled = (control & 1) != 0;
                outputInterruptEnabled = (control & 2) != 0;
            }
        }
        changeListener.run();
        if (signalOutput && settings.isInterruptsSupported()) {
            cpu.signalInterrupt(rst(settings.getOutputInterruptVector()));
        }
    }

    /**
     * Polls the terminal while input interrupts are enabled.
     *
     * @param cycles number of cycles since the previous call
     */
    @Override
    public void passedCycles(long cycles) {
        cyclesToPoll -= cycles;
        if (cyclesToPoll > 0) {
            return;
        }
        cyclesToPoll = INTERRUPT_POLL_CYCLES;
        boolean changed;
        synchronized (this) {
            if (!inputInterruptEnabled || !settings.isInterruptsSupported()) {
                return;
            }
            changed = receive();
        }
        if (changed) {
            changeListener.run();
        }
    }

    @GuardedBy("this")
    private boolean receive() {
        if (received || terminal == null || terminal.read(TERMINAL_STATUS) != TERMINAL_READY) {
            return false;
        }
        receivedData = terminal.read(TERMINAL_DATA);
        received = true;
        if (inputInterruptEnabled && settings.isInterruptsSupported()) {
            cpu.signalInterrupt(rst(settings.getInputInterruptVector()));
        }
        return true;
    }

    static byte[] rst(int vector) {
        return new byte[]{(byte) (0xC7 | (vector << 3))};
    }
}
