/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.plugins.device.kempston.KempstonJoystick.Control;
import net.emustudio.plugins.device.zxspectrum.bus.ZxSpectrumBusImpl;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.emustudio.plugins.device.zxspectrum.ula.api.KempstonInputContext;
import org.junit.Test;

import java.awt.Canvas;
import java.awt.event.KeyEvent;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;
import java.util.Optional;

import static java.awt.event.KeyEvent.*;
import static net.emustudio.plugins.device.kempston.KempstonJoystick.Control.*;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class KempstonJoystickTest {
    private static final Canvas SOURCE = new Canvas();

    @Test
    public void exposesJoystickControlsThroughTheBus() throws Exception {
        long pluginId = 1L;
        ZxSpectrumBus bus = new ZxSpectrumBusImpl();
        ContextPool contexts = mock(ContextPool.class);
        ApplicationApi application = mock(ApplicationApi.class);
        GUI gui = mock(GUI.class);
        expect(application.getDialogs()).andReturn(null);
        expect(application.getGUI()).andReturn(gui);
        expect(application.getContextPool()).andReturn(contexts);
        expect(contexts.get(pluginId, ZxSpectrumBus.class)).andReturn(bus);
        replay(application, contexts, gui);

        DeviceImpl plugin = new DeviceImpl(pluginId, application, PluginSettings.UNAVAILABLE);
        try {
            plugin.initialize();
            KempstonInputContext input = bus.findAttachedDevice(KempstonInputContext.class).orElseThrow();
            input.setActive(true);
            assertTrue(input.onKeyEvent(key(KEY_PRESSED, VK_RIGHT)));
            input.setActive(false);
            assertFalse(input.onKeyEvent(key(KEY_PRESSED, VK_RIGHT)));
        } finally {
            plugin.destroy();
        }
        assertTrue(bus.findAttachedDevice(KempstonInputContext.class).isEmpty());
        verify(application, contexts, gui);
    }

    @Test
    public void defaultKeysReportKempstonBitsAndComposeWhileHeld() {
        KempstonJoystick joystick = new KempstonJoystick(PluginSettings.UNAVAILABLE, null);
        assertEquals(0, read(joystick));
        assertFalse(joystick.onKeyEvent(key(KEY_PRESSED, VK_UP)));
        joystick.setActive(true);
        try {
            assertFalse(joystick.onKeyEvent(key(KEY_PRESSED, VK_A)));
            int[] keys = {VK_RIGHT, VK_LEFT, VK_DOWN, VK_UP, VK_SPACE};
            for (int i = 0; i < keys.length; i++) {
                assertTrue(joystick.onKeyEvent(key(KEY_PRESSED, keys[i])));
                assertEquals(1 << i, read(joystick));
                assertTrue(joystick.onKeyEvent(key(KEY_RELEASED, keys[i])));
                assertEquals(0, read(joystick));
            }

            joystick.onKeyEvent(key(KEY_PRESSED, VK_UP));
            joystick.onKeyEvent(key(KEY_PRESSED, VK_LEFT));
            assertEquals(10, read(joystick));
            joystick.onKeyEvent(key(KEY_PRESSED, VK_SPACE));
            assertEquals(26, read(joystick));
            joystick.onKeyEvent(key(KEY_RELEASED, VK_LEFT));
            assertEquals(24, read(joystick));
        } finally {
            joystick.setActive(false);
        }
        assertEquals(0, read(joystick));
        assertFalse(joystick.onKeyEvent(key(KEY_RELEASED, VK_SPACE)));
        joystick.setActive(true);
        try {
            assertEquals(0, read(joystick));
        } finally {
            joystick.setActive(false);
        }
    }

    @Test
    public void loadsAndSavesAllFiveBindings() {
        PluginSettings settings = mock(PluginSettings.class);
        expect(settings.getInt("rightKey")).andReturn(Optional.of(VK_D));
        expect(settings.getInt("leftKey")).andReturn(Optional.of(VK_A));
        expect(settings.getInt("downKey")).andReturn(Optional.of(VK_S));
        expect(settings.getInt("upKey")).andReturn(Optional.of(VK_W));
        expect(settings.getInt("fireKey")).andReturn(Optional.of(VK_F));
        settings.set("rightKey", VK_L);
        settings.set("leftKey", VK_J);
        settings.set("downKey", VK_K);
        settings.set("upKey", VK_I);
        settings.set("fireKey", VK_M);
        replay(settings);

        KempstonJoystick joystick = new KempstonJoystick(settings, null);
        assertEquals(VK_D, joystick.getKey(RIGHT));
        assertEquals(VK_A, joystick.getKey(LEFT));
        assertEquals(VK_S, joystick.getKey(DOWN));
        assertEquals(VK_W, joystick.getKey(UP));
        assertEquals(VK_F, joystick.getKey(FIRE));
        joystick.setActive(true);
        try {
            assertTrue(joystick.onKeyEvent(key(KEY_PRESSED, VK_F)));
            assertEquals(16, read(joystick));
            Map<Control, Integer> bindings = Map.of(RIGHT, VK_L, LEFT, VK_J, DOWN, VK_K, UP, VK_I, FIRE, VK_M);
            joystick.setKeys(bindings);
            assertEquals(0, read(joystick));
            assertFalse(joystick.onKeyEvent(key(KEY_PRESSED, VK_F)));
            assertTrue(joystick.onKeyEvent(key(KEY_PRESSED, VK_M)));
            assertEquals(16, read(joystick));
        } finally {
            joystick.setActive(false);
        }
        verify(settings);
    }

    @Test
    public void linuxGamepadEventsReportDirectionsDeadZoneAndFire() {
        int state = gamepadEvent(0, 0x82, 0, 32_767);
        assertEquals(1, state);
        state = gamepadEvent(state, 2, 1, -32_767);
        assertEquals(9, state);
        state = gamepadEvent(state, 1, 0, 1);
        assertEquals(25, state);
        state = gamepadEvent(state, 2, 0, -32_767);
        assertEquals(26, state);
        state = gamepadEvent(state, 2, 1, 32_767);
        assertEquals(22, state);
        assertEquals(state, gamepadEvent(state, 1, 1, 1));
        state = gamepadEvent(state, 2, 0, -2000);
        state = gamepadEvent(state, 2, 1, 2000);
        assertEquals(16, state);
        assertEquals(0, gamepadEvent(state, 1, 0, 0));
    }

    private static int gamepadEvent(int state, int type, int number, int value) {
        ByteBuffer event = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder());
        event.putShort(4, (short) value);
        event.put(6, (byte) type);
        event.put(7, (byte) number);
        return LinuxGamepad.decodeEvent(state, event);
    }

    private static int read(KempstonJoystick joystick) {
        return joystick.readData(KempstonJoystick.PORT);
    }

    private static KeyEvent key(int event, int keyCode) {
        return new KeyEvent(SOURCE, event, 0, 0, keyCode, CHAR_UNDEFINED);
    }
}
