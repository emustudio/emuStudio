/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio.gui;

/**
 * Meaning of bits in the control register of a Motorola 6820, as the CPU reads it.
 */
final class ControlRegister {
    private static final String[] LINE2_OUTPUT_MODES = {"handshake", "pulse", "low", "high"};

    private final int value;

    ControlRegister(int value) {
        this.value = value;
    }

    boolean isDataSelected() {
        return isSet(2);
    }

    boolean isLine1Flag() {
        return isSet(7);
    }

    boolean isLine1InterruptEnabled() {
        return isSet(0);
    }

    String getLine1Mode() {
        return edge(1);
    }

    boolean isLine2Output() {
        return isSet(5);
    }

    boolean isLine2Flag() {
        return !isLine2Output() && isSet(6);
    }

    /**
     * Bit 3 enables the interrupt only if the line is an input; otherwise it is a part of the output mode.
     */
    boolean isLine2InterruptEnabled() {
        return !isLine2Output() && isSet(3);
    }

    String getLine2Mode() {
        return isLine2Output() ? "output, " + LINE2_OUTPUT_MODES[(value >>> 3) & 3] : "input, " + edge(4);
    }

    boolean isInterruptRequested() {
        return (isLine1Flag() && isLine1InterruptEnabled()) || (isLine2Flag() && isLine2InterruptEnabled());
    }

    private String edge(int bit) {
        return isSet(bit) ? "rising edge" : "falling edge";
    }

    private boolean isSet(int bit) {
        return (value & (1 << bit)) != 0;
    }
}
