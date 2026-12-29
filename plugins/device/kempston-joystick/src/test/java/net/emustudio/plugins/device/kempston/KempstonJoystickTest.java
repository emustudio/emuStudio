/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.plugins.device.zxspectrum.bus.api.JoystickKeys;
import net.emustudio.plugins.device.zxspectrum.bus.api.PortDevice;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import org.easymock.Capture;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class KempstonJoystickTest {
    private final Capture<DeviceContext<Byte>> port = newCapture();
    private final Capture<JoystickKeys> keys = newCapture();
    private boolean romOverlaid;

    @Test
    public void testDefaultKeys() throws Exception {
        createDevice(Map.of()).initialize();
        Key.Code[] codes = {Key.Code.RIGHT, Key.Code.LEFT, Key.Code.DOWN, Key.Code.UP, Key.Code.SPACE};
        for (int bit = 0; bit < codes.length; bit++) {
            assertTrue(press(codes[bit], true));
            assertEquals(1 << bit, read());
            assertTrue(press(codes[bit], false));
            assertEquals(0, read());
        }
        assertFalse(press(Key.Code.A, true));

        press(Key.Code.UP, true);
        press(Key.Code.SPACE, true);
        assertEquals(8 | 16, read());
        keys.getValue().focusChanged(false);
        assertEquals(0, read());
    }

    @Test
    public void testKeysFromSettings() throws Exception {
        createDevice(Map.of(DeviceImpl.UP_KEY, Key.Code.Q, DeviceImpl.FIRE_KEY, Key.Code.NUMPAD_0)).initialize();
        assertFalse(press(Key.Code.UP, true));
        press(Key.Code.Q, true);
        press(Key.Code.NUMPAD_0, true);
        assertEquals(8 | 16, read());
    }

    @Test
    public void testGamepadWorksOnlyWhileWindowHasFocus() {
        KempstonJoystick joystick = new KempstonJoystick(Map.of(Key.Code.UP, KempstonJoystick.UP),
                () -> KempstonJoystick.FIRE, () -> false);
        assertEquals(0, joystick.getState());
        joystick.focusChanged(true);
        assertEquals(KempstonJoystick.FIRE, joystick.getState());
        joystick.focusChanged(false);
        assertEquals(0, joystick.getState());
    }

    @Test
    public void testDoesNotAnswerWhileRomOfOtherDeviceIsActive() throws Exception {
        createDevice(Map.of()).initialize();
        PortDevice device = (PortDevice) port.getValue();
        assertTrue(device.canRead(0x1F));
        romOverlaid = true;
        assertFalse(device.canRead(0x1F));
    }

    @Test
    public void testGamepadEvents() {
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
        assertEquals("Other buttons are ignored", state, gamepadEvent(state, 1, 1, 1));
        state = gamepadEvent(state, 2, 0, -2000);
        state = gamepadEvent(state, 2, 1, 2000);
        assertEquals("The stick is in the middle", 16, state);
        assertEquals(0, gamepadEvent(state, 1, 0, 0));
    }

    private DeviceImpl createDevice(Map<String, Key.Code> settingValues) {
        ZxSpectrumBus bus = createNiceMock(ZxSpectrumBus.class);
        expect(bus.attachDevice(eq(0x1F), capture(port))).andReturn(true);
        bus.setJoystickKeys(capture(keys));
        expect(bus.isRomOverlaid()).andAnswer(() -> romOverlaid).anyTimes();
        ContextPool contextPool = createNiceMock(ContextPool.class);
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        PluginSettings settings = createMock(PluginSettings.class);
        try {
            expect(contextPool.getOrThrow(ZxSpectrumBus.class)).andReturn(bus).anyTimes();
        } catch (PluginInitializationException e) {
            throw new AssertionError(e);
        }
        expect(applicationApi.getContextPool()).andReturn(contextPool).anyTimes();
        expect(applicationApi.getRunMode()).andReturn(RunMode.CLI_AUTO).anyTimes();
        expect(settings.get(anyString(), eq(Key.Code.class)))
                .andAnswer(() -> Optional.ofNullable(settingValues.get((String) getCurrentArgument(0)))).anyTimes();
        replay(bus, contextPool, applicationApi, settings);
        return new DeviceImpl(1, applicationApi, settings);
    }

    private int read() {
        return port.getValue().read(0x1F);
    }

    private boolean press(Key.Code key, boolean pressed) {
        return keys.getValue().keyChanged(new KeyEvent(Key.of(key), '\0', pressed));
    }

    private static int gamepadEvent(int state, int type, int number, int value) {
        ByteBuffer event = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder());
        event.putShort(4, (short) value);
        event.put(6, (byte) type);
        event.put(7, (byte) number);
        return LinuxGamepad.decodeEvent(state, event);
    }
}
