/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.display;

import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class PortTest {
    private final Keyboard keyboard = new Keyboard();
    private final Screen screen = new Screen(new MemoryStub(), 0);
    private final Port port = new Port(keyboard, screen);

    @Test
    public void testOutSetsBorderFromLowBits() {
        port.write(0x00FE, (byte) 0x1D); // MIC and speaker bits are ignored

        assertEquals(5, screen.getBorder());
    }

    @Test
    public void testInSelectsHalfRowsByHighByte() {
        keyboard.keyChanged(new KeyEvent(Key.of(Key.Code.V), 'v', true));
        keyboard.keyChanged(new KeyEvent(Key.of(Key.Code.B), 'b', true));

        assertEquals((byte) 0xEF, (byte) port.read(0xFEFE));
        assertEquals((byte) 0xEF, (byte) port.read(0x7FFE));
        assertEquals((byte) 0xEF, (byte) port.read(0x7EFE));
        assertEquals((byte) 0xFF, (byte) port.read(0xFDFE));
    }
}
