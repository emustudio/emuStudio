/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpit.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

/** Three independent counters on an Intel 8253. The motherboard supplies input ticks. */
public interface PitContext extends DeviceContext<Byte> {
    /** Reads a byte from the channel 0 register. */
    @Override default Byte readData() { return (byte) read(0); }

    /** Writes a byte to the channel 0 register. */
    @Override default void writeData(Byte value) { write(0, value & 0xff); }

    @Override default Class<Byte> getDataType() { return Byte.class; }

    /**
     * Advance a channel by the specified number of input clocks.
     * @param channel timer channel, from 0 to 2
     * @param ticks elapsed input clocks
     * @return number of terminal events during the interval
     */
    int advance(int channel, int ticks);
    /**
     * Read a timer counter.
     * @param register offset from the PIT base, from 0 to 3
     * @return unsigned byte, or {@code 0xff} for the control register
     */
    int read(int register);
    /**
     * Write a counter or the control register.
     * @param register offset from the PIT base, from 0 to 3
     * @param value unsigned byte
     */
    void write(int register, int value);
    /**
     * Drive the gate input of a counter.
     * @param channel timer channel, from 0 to 2
     * @param high true for a high gate signal
     */
    void gate(int channel, boolean high);
    /**
     * Sample the output without advancing the counter.
     * @param channel timer channel, from 0 to 2
     * @return true for a high output
     */
    boolean output(int channel);
}
