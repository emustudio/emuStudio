/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080.api;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.cpu.CPUContext;


/**
 * Extended CPU context for 8080 processor.
 */
public interface Context8080 extends CPUContext {

    /**
     * Attach a device into the CPU.
     *
     * @param port   CPU port where the device should be attached
     * @param device the device
     * @return true on success, false otherwise
     */
    boolean attachDevice(int port, DeviceContext<Integer, Integer> device);

    /**
     * Attach a device whose full I/O address is decoded separately for reads and writes.
     * A shared bus asks the context whether the device responds.
     * A direct CPU connection attaches the device to its low-byte slot as usual.
     */
    default boolean attachDecodedDevice(int port, DecodedPortContext device) {
        return attachDevice(port, device);
    }

    /**
     * Detach a device from the CPU.
     *
     * @param port the CPU port number which will be freed.
     */
    void detachDevice(int port);

    /**
     * Detach a device from its port. A shared bus can use the device to release only its attachment.
     */
    default void detachDevice(int port, DeviceContext<Integer, Integer> device) {
        detachDevice(port);
    }

    /**
     * Sets the target clock in kHz for the next run.
     *
     * @param frequency positive frequency in kHz
     * @throws IllegalArgumentException if the frequency is zero or negative
     * @throws UnsupportedOperationException if this context exposes a read-only clock
     */
    default void setCPUFrequency(int frequency) {
        throw new UnsupportedOperationException("This context does not control the CPU clock");
    }

    /** Signals displayed on an Intel 8080 front panel. */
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

    /** Whether this CPU supports front panel bus capture and manual memory controls. */
    default boolean isFrontPanelSupported() {
        return false;
    }

    /** Returns the latest logical bus transfer, which is safe to sample from the UI thread. */
    default Sample sample() {
        throw new UnsupportedOperationException();
    }

    default void setBusCaptureEnabled(boolean enabled) {
        throw new UnsupportedOperationException();
    }

    /** Reads memory and moves the instruction pointer. Call while paused on the machine worker. */
    default void examine(int address) {
        throw new UnsupportedOperationException();
    }

    /** Writes memory and moves the instruction pointer. Call while paused on the machine worker. */
    default void deposit(int address, int data) {
        throw new UnsupportedOperationException();
    }

    /** Controls writes from the CPU and panel. Call while paused on the machine worker. */
    default void setWriteProtected(boolean protectedMemory) {
        throw new UnsupportedOperationException();
    }
}
