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
