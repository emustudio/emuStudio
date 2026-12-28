/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcspeaker.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

/**
 * Consumes the sampled digital line presented to a PC speaker.
 */
public interface SpeakerContext extends DeviceContext<SpeakerContext.Signal> {
    @Override
    default Class<Signal> getDataType() {
        return Signal.class;
    }

    @Override
    default boolean canRead() {
        return false;
    }

    @Override
    default boolean canWrite() {
        return true;
    }

    @Override
    default Signal read(int address) {
        throw new UnsupportedOperationException("The PC speaker only accepts input");
    }

    /** Supplies a digital sample and its duration to the speaker at address 0. */
    @Override
    default void write(int address, Signal signal) {
        advance(signal.cycles, signal.enabled, signal.level);
    }

    /**
     * Set the frequency of the clock driving {@link #advance}.
     *
     * @param frequencyKhz positive input frequency in kHz
     */
    void setClockKhz(int frequencyKhz);

    /**
     * Advance audio time at the supplied digital level.
     *
     * @param cycles  number of elapsed input cycles
     * @param enabled true while the speaker is driven
     * @param level   current timer output
     */
    void advance(int cycles, boolean enabled, boolean level);

    /** A digital speaker sample held for the specified number of input cycles. */
    final class Signal {
        private final int cycles;
        private final boolean enabled;
        private final boolean level;

        public Signal(int cycles, boolean enabled, boolean level) {
            this.cycles = cycles;
            this.enabled = enabled;
            this.level = level;
        }
    }
}
