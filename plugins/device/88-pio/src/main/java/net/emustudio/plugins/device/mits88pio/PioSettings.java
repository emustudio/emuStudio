/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio;

import net.emustudio.emulib.application.PluginSettings;
import net.jcip.annotations.Immutable;

/**
 * Settings of the board. They are read once.
 */
@Immutable
public final class PioSettings {
    public static final String BOARD_TYPE = "board_type";
    public static final String BASE_PORT = "base_port";
    public static final String PIA_COUNT = "pia_count";
    public static final String INTERRUPT_VECTOR = "interrupt_vector";

    static final String BOARD_88_PIO = "88-PIO";
    static final String BOARD_88_4PIO = "88-4PIO";

    private final boolean fourPio;
    private final int basePort;
    private final int piaCount;
    private final int interruptVector;

    /**
     * Reads the settings.
     *
     * @param settings settings of the plugin
     * @throws IllegalArgumentException if a setting is invalid
     */
    PioSettings(PluginSettings settings) {
        String boardType = settings.getString(BOARD_TYPE).orElse(BOARD_88_4PIO);
        if (!boardType.equals(BOARD_88_PIO) && !boardType.equals(BOARD_88_4PIO)) {
            throw new IllegalArgumentException("Unknown board type: " + boardType);
        }
        fourPio = boardType.equals(BOARD_88_4PIO);
        basePort = settings.getInt(BASE_PORT).orElse(fourPio ? 0xA0 : 0x04);
        piaCount = settings.getInt(PIA_COUNT).orElse(2);
        interruptVector = settings.getInt(INTERRUPT_VECTOR).orElse(7);
        if (interruptVector < 0 || interruptVector > 7) {
            throw new IllegalArgumentException("Interrupt vector must be 0 - 7, but it is " + interruptVector);
        }
    }

    public boolean isFourPio() {
        return fourPio;
    }

    public int getBasePort() {
        return basePort;
    }

    public int getPiaCount() {
        return piaCount;
    }

    public int getInterruptVector() {
        return interruptVector;
    }
}
