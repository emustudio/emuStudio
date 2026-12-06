/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus.api;

/** A peripheral ROM that replaces the Spectrum ROM during selected CPU accesses. */
public interface SpectrumRomOverlay {
    void opcodeFetch(int address, boolean basicRomSelected);
    boolean isActive();
    byte readRom(int address);

    default void reset() {
    }
}
