/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcspeaker.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

/** Consumes the sampled digital line presented to a PC speaker. */
public interface SpeakerContext extends DeviceContext<Boolean> {
    /**
     * Set the frequency of the clock driving {@link #advance}.
     * @param frequencyKhz positive input frequency in kHz
     */
    void setClockKhz(int frequencyKhz);
    /**
     * Advance audio time using the level last supplied through {@link #writeData}.
     * @param cycles number of elapsed input cycles
     * @param enabled true while the speaker is driven
     */
    void advance(int cycles, boolean enabled);
}
