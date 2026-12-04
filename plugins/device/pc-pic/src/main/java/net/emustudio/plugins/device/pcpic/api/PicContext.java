/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpic.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

/** One programmable 8259A interrupt controller. Access registers from the guest execution thread. */
public interface PicContext extends DeviceContext<Byte> {
    /** Reads a byte from the command/status register. */
    @Override default Byte readData() { return (byte) read(0); }

    /** Writes a byte to the command/status register. */
    @Override default void writeData(Byte value) { write(0, value & 0xff); }

    @Override default Class<Byte> getDataType() { return Byte.class; }

    /**
     * Latch a rising edge on an interrupt input.
     * @param irq input line, from 0 to 7
     */
    void raise(int irq);
    /**
     * Acknowledge the highest priority unmasked interrupt.
     * @return interrupt vector, or {@code -1} when the CPU has no pending interrupt
     */
    int acknowledge();
    /**
     * Read a controller register.
     * @param register 0 for command/status, 1 for the mask
     * @return unsigned byte
     */
    int read(int register);
    /**
     * Write a controller register.
     * @param register 0 for command, 1 for data
     * @param value unsigned byte
     */
    void write(int register, int value);
}
