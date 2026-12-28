/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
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
        control.clearReadCommand();
    }
}
