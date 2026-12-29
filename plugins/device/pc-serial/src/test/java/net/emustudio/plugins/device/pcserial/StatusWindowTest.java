/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcserial;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class StatusWindowTest {
    @Test
    public void speedComesFromTheDivisor() {
        assertEquals("Not set", StatusWindow.formatSpeed(0));
        assertEquals("9600 Bd (divisor 12)", StatusWindow.formatSpeed(12));
        assertEquals("2 Bd (divisor 65535)", StatusWindow.formatSpeed(0xffff));
    }

    @Test
    public void frameComesFromTheLineControl() {
        assertEquals("8 data bits, no parity, 1 stop bit", StatusWindow.formatFrame(0x03));
        assertEquals("7 data bits, even parity, 2 stop bits", StatusWindow.formatFrame(0x1e));
        assertEquals("5 data bits, odd parity, 1.5 stop bits", StatusWindow.formatFrame(0x0c));
        assertEquals("8 data bits, mark parity, 1 stop bit", StatusWindow.formatFrame(0x2b));
        assertEquals("8 data bits, space parity, 1 stop bit", StatusWindow.formatFrame(0x3b));
    }

    @Test
    public void interruptWithoutOut2IsBlocked() {
        assertEquals("None", StatusWindow.formatInterrupt(1, 0));
        assertEquals("Received data", StatusWindow.formatInterrupt(4, 0x08));
        assertEquals("Modem status (blocked, OUT2 is 0)", StatusWindow.formatInterrupt(0, 0));
    }
}
