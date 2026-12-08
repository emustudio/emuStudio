/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh.commands;

public class GenInterrupt implements Command {
    public final static GenInterrupt INS = new GenInterrupt();

    private boolean awaitingData;

    @Override
    public void reset(Control control) {
        awaitingData = false;
    }

    @Override
    public void write(byte data, Control control) {
        if (!awaitingData) {
            // The first byte is the unused interrupt vector.
            awaitingData = true;
        } else {
            control.getCpu().signalInterrupt(new byte[]{data});
            awaitingData = false;
            control.clearCommand();
        }
    }

    @Override
    public void start(Control control) {
        control.clearReadCommand();
    }
}
