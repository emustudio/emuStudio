/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh.commands;

import net.emustudio.emulib.number.Numbers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GenInterrupt implements Command {
    private static final Logger LOGGER = LoggerFactory.getLogger(GenInterrupt.class);
    public final static GenInterrupt INS = new GenInterrupt();

    private int genInterruptPos = 0; // determines state for receiving interrupt vector and data
    private int genInterruptVec = 0; // stores interrupt vector

    @Override
    public void reset(Control control) {
        genInterruptPos = 0;
    }

    @Override
    public void write(byte data, Control control) {
        if (genInterruptPos == 0) {
            genInterruptVec = data; // interrupt vector is not used.
            genInterruptPos = 1;
        } else {
            genInterruptPos = 0;
            control.clearCommand();
            try {
                control.getCpu().signalInterrupt(new byte[]{data});
            } catch (IllegalArgumentException e) {
                LOGGER.warn("SIMH: Interrupt with the data bus value {} is not supported", Numbers.formatHex(data & 0xFF, 8));
            }
        }
    }

    @Override
    public void start(Control control) {
        reset(control);
        control.clearReadCommand();
    }
}
