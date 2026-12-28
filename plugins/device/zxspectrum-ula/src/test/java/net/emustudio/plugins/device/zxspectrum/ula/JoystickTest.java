/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import org.junit.Test;

import static net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile.*;
import static org.junit.Assert.*;

public class JoystickTest {
    private static final int HALF_ROW_12345 = 0xF7;
    private static final int HALF_ROW_09876 = 0xEF;

    private BusStub bus;
    private Joystick joystick;

    private void createJoystick(ModelProfile profile, int port) {
        bus = new BusStub(profile);
        joystick = new Joystick(bus);
        joystick.connect(port);
    }

    private boolean press(Key.Code code) {
        return joystick.keyChanged(new KeyEvent(Key.of(code), KeyEvent.NO_CHARACTER, true));
    }

    private void assertKeys(int highByte, String keys, Key.Code... codes) {
        for (int i = 0; i < codes.length; i++) {
            joystick.focusLost();
            assertTrue(press(codes[i]));
            int key = Keyboard.key(keys.charAt(i));
            assertEquals(codes[i].toString(), 0xFF & ~(1 << key % Keyboard.KEYS_IN_HALF_ROW), joystick.readKeys(highByte));
        }
    }

    @Test
    public void testNotConnectedJoystickLeavesKeysToKeyboard() {
        createJoystick(PENTAGON_128K, Joystick.NOT_CONNECTED);

        assertFalse(press(Key.Code.LEFT));
        assertTrue(bus.joysticks.isEmpty());
    }

    @Test
    public void testKempstonSendsDirections() {
        createJoystick(PENTAGON_128K, 1);
        assertEquals(0, (int) bus.joysticks.get(1));

        press(Key.Code.UP);
        press(Key.Code.RIGHT);
        press(Key.Code.SPACE);
        assertEquals(0b11001, (int) bus.joysticks.get(1));
        assertFalse(press(Key.Code.A));

        joystick.keyChanged(new KeyEvent(Key.of(Key.Code.UP), KeyEvent.NO_CHARACTER, false));
        assertEquals(0b10001, (int) bus.joysticks.get(1));
        joystick.focusLost();
        assertEquals(0, (int) bus.joysticks.get(1));
    }

    @Test
    public void testChangeOfPortDisconnectsPrevious() {
        createJoystick(DIDAKTIK_GAMA_89, 1);
        press(Key.Code.UP);

        joystick.connect(2);

        assertEquals(-1, (int) bus.joysticks.get(1));
        assertEquals(0, (int) bus.joysticks.get(2));
    }

    @Test
    public void testSinclairJoysticksPressKeys() {
        Key.Code[] directions = {Key.Code.LEFT, Key.Code.RIGHT, Key.Code.DOWN, Key.Code.UP, Key.Code.SPACE};

        createJoystick(ZX_SPECTRUM_PLUS_2, 1);
        assertKeys(HALF_ROW_09876, "67890", directions);
        assertEquals(0xFF, joystick.readKeys(HALF_ROW_12345));

        createJoystick(ZX_SPECTRUM_PLUS_2, 2);
        assertKeys(HALF_ROW_12345, "12345", directions);
        assertEquals(0xFF, joystick.readKeys(HALF_ROW_09876));
        assertTrue(bus.joysticks.isEmpty());
    }
}
