/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio.gui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ControlRegisterTest {

    @Test
    public void testFlagRequestsInterruptOnlyIfItIsEnabled() {
        assertFalse(new ControlRegister(0x80).isInterruptRequested());
        assertTrue(new ControlRegister(0x81).isInterruptRequested());
        assertFalse(new ControlRegister(0x40).isInterruptRequested());
        assertTrue(new ControlRegister(0x48).isInterruptRequested());
        assertFalse("each flag has its own enable bit", new ControlRegister(0x88).isInterruptRequested());
        assertFalse("each flag has its own enable bit", new ControlRegister(0x41).isInterruptRequested());
    }

    @Test
    public void testEdgesOfInputLines() {
        assertEquals("falling edge", new ControlRegister(0).getLine1Mode());
        assertEquals("rising edge", new ControlRegister(0x02).getLine1Mode());
        assertEquals("input, falling edge", new ControlRegister(0x08).getLine2Mode());
        assertEquals("input, rising edge", new ControlRegister(0x10).getLine2Mode());
    }

    @Test
    public void testLine2AsOutputHasModeInsteadOfInterrupt() {
        assertEquals("output, handshake", new ControlRegister(0x20).getLine2Mode());
        assertEquals("output, pulse", new ControlRegister(0x28).getLine2Mode());
        assertEquals("output, low", new ControlRegister(0x30).getLine2Mode());
        assertEquals("output, high", new ControlRegister(0x38).getLine2Mode());
        assertFalse(new ControlRegister(0x28).isLine2InterruptEnabled());
        assertFalse(new ControlRegister(0x68).isInterruptRequested());
    }
}
