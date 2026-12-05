/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcspeaker.api;

import net.emustudio.emulib.plugin.Context;

/**
 * Consumes the sampled digital line presented to a PC speaker.
 */
public interface SpeakerContext extends Context {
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
}
