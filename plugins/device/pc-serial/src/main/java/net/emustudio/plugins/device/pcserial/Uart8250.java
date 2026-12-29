/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcserial;

import net.emustudio.plugins.device.ibmxt.api.XtExpansionContext;

import java.util.ArrayDeque;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * UART Intel 8250 with a clock derived from the CPU cycles.
 */
final class Uart8250 implements XtExpansionContext.PortDevice {
    private static final int EMPTY = -1;
    private static final int DIVISOR_ACCESS = 0x80;
    private static final int LOOPBACK = 0x10;
    static final int OUT2 = 0x08;
    static final int MODEM_INTERRUPT = 0;
    static final int NO_INTERRUPT = 1;
    static final int TRANSMITTER_INTERRUPT = 2;
    static final int RECEIVER_INTERRUPT = 4;
    static final int LINE_INTERRUPT = 6;
    private static final int OVERRUN = 2;
    private static final int INPUT_CAPACITY = 4096;

    private final Runnable raiseInterrupt;
    private final IntConsumer transmit;
    private final IntSupplier externalInput;
    private final ArrayDeque<Integer> loopbackInput = new ArrayDeque<>();
    private final BooleanSupplier connected;
    private int externalModemStatus;
    private int divisor, interruptEnable, lineControl, modemControl, modemDelta, scratch;
    private int receiver = EMPTY, receiverShift = EMPTY;
    private int holding = EMPTY, transmitter = EMPTY;
    private long receiveCycles, transmitCycles;
    private boolean overrun, transmitterInterrupt = true, interruptRaised, internalTransmit;

    Uart8250(Runnable raiseInterrupt, IntConsumer transmit, IntSupplier externalInput, BooleanSupplier connected) {
        this.raiseInterrupt = raiseInterrupt;
        this.transmit = transmit;
        this.externalInput = externalInput;
        // A connected local endpoint reports CTS, DSR and carrier. It never signals a ring.
        this.connected = connected;
        this.externalModemStatus = connected.getAsBoolean() ? 0xb0 : 0;
    }

    synchronized void reset() {
        divisor = interruptEnable = lineControl = modemControl = modemDelta = scratch = 0;
        receiver = receiverShift = holding = transmitter = EMPTY;
        receiveCycles = transmitCycles = 0;
        loopbackInput.clear();
        overrun = interruptRaised = internalTransmit = false;
        transmitterInterrupt = true;
        externalModemStatus = connected.getAsBoolean() ? 0xb0 : 0;
    }

    /**
     * Reads the registers without the side effects which a read by the guest has.
     */
    synchronized Status snapshot() {
        return new Status(this);
    }

    synchronized void offerInput(int data) {
        if ((modemControl & LOOPBACK) != 0) return;
        if (loopbackInput.size() == INPUT_CAPACITY) {
            overrun = true;
            updateInterrupt();
            return;
        }
        loopbackInput.add(data & 0xff);
    }

    @Override
    public synchronized int read(int register) {
        int result;
        switch (register) {
            case 0:
                if ((lineControl & DIVISOR_ACCESS) != 0) return divisor & 0xff;
                result = receiver == EMPTY ? 0 : receiver;
                receiver = EMPTY;
                break;
            case 1:
                return (lineControl & DIVISOR_ACCESS) != 0 ? divisor >>> 8 : interruptEnable;
            case 2:
                result = interruptIdentification();
                if (result == TRANSMITTER_INTERRUPT) transmitterInterrupt = false;
                break;
            case 3:
                return lineControl;
            case 4:
                return modemControl;
            case 5:
                result = lineStatus();
                overrun = false;
                break;
            case 6:
                result = modemStatus() | modemDelta;
                modemDelta = 0;
                break;
            case 7:
                return scratch;
            default:
                return 0xff;
        }
        updateInterrupt();
        return result;
    }

    @Override
    public synchronized void write(int register, int data) {
        data &= 0xff;
        boolean divisorAccess = (lineControl & DIVISOR_ACCESS) != 0;
        switch (register) {
            case 0:
                if (divisorAccess) {
                    divisor = (divisor & 0xff00) | data;
                } else {
                    holding = data;
                    transmitterInterrupt = false;
                }
                break;
            case 1:
                if (divisorAccess) {
                    divisor = (divisor & 0xff) | (data << 8);
                } else {
                    if ((interruptEnable & 2) == 0 && (data & 2) != 0 && holding == EMPTY) {
                        transmitterInterrupt = true;
                    }
                    interruptEnable = data & 0x0f;
                }
                break;
            case 3:
                lineControl = data;
                break;
            case 4:
                int previousStatus = modemStatus();
                modemControl = data & 0x1f;
                latchModemDelta(previousStatus);
                break;
            case 7:
                scratch = data;
                break;
            default:
                return; // No FIFO control register on the 8250.
        }
        updateInterrupt();
    }

    @Override
    public synchronized void advance(int cycles, int clockKhz) {
        int previousStatus = modemStatus();
        externalModemStatus = connected.getAsBoolean() ? 0xb0 : 0;
        latchModemDelta(previousStatus);
        if (transmitter == EMPTY && holding != EMPTY) {
            transmitter = holding & dataMask();
            holding = EMPTY;
            internalTransmit = (modemControl & LOOPBACK) != 0;
            transmitCycles = frameCycles(clockKhz);
            transmitterInterrupt = true;
        }

        // Input is not consumed until a guest program sets the divisor
        if (receiverShift == EMPTY && divisor != 0 && (modemControl & LOOPBACK) == 0) {
            receiverShift = loopbackInput.isEmpty() ? externalInput.getAsInt() : loopbackInput.removeFirst();
            if (receiverShift != EMPTY) receiveCycles = frameCycles(clockKhz);
        }
        if (receiverShift != EMPTY && (receiveCycles -= cycles) <= 0) {
            if ((modemControl & LOOPBACK) == 0) receive(receiverShift & dataMask());
            receiverShift = EMPTY;
        }

        if (transmitter != EMPTY && (transmitCycles -= cycles) <= 0) {
            if (internalTransmit) receive(transmitter);
            else transmit.accept(transmitter);
            transmitter = EMPTY;
        }
        updateInterrupt();
    }

    private int dataMask() {
        return (1 << (5 + (lineControl & 3))) - 1;
    }

    private long frameCycles(int clockKhz) {
        int dataBits = 5 + (lineControl & 3);
        int halfStopBits = (lineControl & 4) == 0 ? 2 : dataBits == 5 ? 3 : 4;
        int halfBits = 2 * (1 + dataBits + ((lineControl & 8) != 0 ? 1 : 0)) + halfStopBits;
        return Math.max(1, (long) halfBits * Math.max(divisor, 1) * clockKhz * 1000 / 230400);
    }

    private void receive(int data) {
        if (receiver != EMPTY) overrun = true;
        receiver = data;
    }

    private int lineStatus() {
        return (receiver != EMPTY ? 1 : 0) | (overrun ? OVERRUN : 0)
                | (holding == EMPTY ? 0x20 : 0)
                | (holding == EMPTY && transmitter == EMPTY ? 0x40 : 0);
    }

    private int modemStatus() {
        if ((modemControl & LOOPBACK) == 0) return externalModemStatus;
        return ((modemControl & 1) << 5) | ((modemControl & 2) << 3)
                | ((modemControl & 4) << 4) | ((modemControl & OUT2) << 4);
    }

    private void latchModemDelta(int previousStatus) {
        int status = modemStatus();
        modemDelta |= ((previousStatus ^ status) >>> 4) & 0x0b;
        if ((previousStatus & 0x40) != 0 && (status & 0x40) == 0) modemDelta |= 4;
    }

    private int interruptIdentification() {
        if ((interruptEnable & 4) != 0 && overrun) return LINE_INTERRUPT;
        if ((interruptEnable & 1) != 0 && receiver != EMPTY) return RECEIVER_INTERRUPT;
        if ((interruptEnable & 2) != 0 && transmitterInterrupt) return TRANSMITTER_INTERRUPT;
        if ((interruptEnable & 8) != 0 && modemDelta != 0) return MODEM_INTERRUPT;
        return NO_INTERRUPT;
    }

    private void updateInterrupt() {
        boolean asserted = (modemControl & OUT2) != 0 && interruptIdentification() != NO_INTERRUPT;
        if (asserted && !interruptRaised) raiseInterrupt.run();
        interruptRaised = asserted;
    }

    static final class Status {
        final int divisor, interruptEnable, lineControl, modemControl, lineStatus, modemStatus, interrupt;
        final boolean connected;

        private Status(Uart8250 uart) {
            divisor = uart.divisor;
            interruptEnable = uart.interruptEnable;
            lineControl = uart.lineControl;
            modemControl = uart.modemControl;
            lineStatus = uart.lineStatus();
            modemStatus = uart.modemStatus() | uart.modemDelta;
            interrupt = uart.interruptIdentification();
            connected = uart.externalModemStatus != 0;
        }
    }
}
