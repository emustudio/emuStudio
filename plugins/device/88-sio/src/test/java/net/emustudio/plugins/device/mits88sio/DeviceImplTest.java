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
package net.emustudio.plugins.device.mits88sio;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import org.easymock.Capture;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class DeviceImplTest {
    private Context8080 cpu;
    private TerminalStub terminal;
    private TestSettings settings;

    @Before
    public void setUp() {
        cpu = createMock(Context8080.class);
        expect(cpu.isPassedCyclesSupported()).andReturn(true).anyTimes();
        terminal = new TerminalStub();
        settings = new TestSettings();
    }

    @SuppressWarnings("unchecked")
    private DeviceImpl createDevice(DeviceContext<?> device) throws PluginInitializationException {
        ContextPool pool = createMock(ContextPool.class);
        expect(pool.getOrThrow(Context8080.class)).andReturn(cpu).anyTimes();
        expect(pool.get(DeviceContext.class)).andReturn(Optional.ofNullable((DeviceContext) device)).anyTimes();
        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        replay(pool, api, cpu);
        return new DeviceImpl(0L, api, settings);
    }

    @Test
    public void testChannelsAreAttachedToConfiguredPortsAndDetachedOnDestroy() throws PluginInitializationException {
        settings.with(SioSettings.STATUS_PORTS, List.of(0x10L, 0x20L)).with(SioSettings.DATA_PORTS, List.of(0x11L));
        Capture<DeviceContext<Byte>> control = newCapture();
        Capture<DeviceContext<Byte>> control2 = newCapture();
        Capture<DeviceContext<Byte>> data = newCapture();
        expect(cpu.attachDevice(eq(0x10), capture(control))).andReturn(true);
        expect(cpu.attachDevice(eq(0x20), capture(control2))).andReturn(true);
        expect(cpu.attachDevice(eq(0x11), capture(data))).andReturn(true);
        cpu.addPassedCyclesListener(anyObject());
        cpu.detachDevice(0x10);
        cpu.detachDevice(0x20);
        cpu.detachDevice(0x11);
        cpu.removePassedCyclesListener(anyObject());

        DeviceImpl device = createDevice(terminal);
        device.initialize();

        assertSame(control.getValue(), control2.getValue());
        terminal.type("A");
        assertEquals(0x23, (byte) control.getValue().read(0x10));
        assertEquals('A', (byte) data.getValue().read(0x1211));
        data.getValue().write(0x3411, (byte) 'B');
        assertEquals(List.of((byte) 'B'), terminal.printed);

        device.destroy();
        verify(cpu);
    }

    @Test
    public void testWorksWithoutTerminal() throws PluginInitializationException {
        Capture<DeviceContext<Byte>> control = newCapture();
        expect(cpu.attachDevice(eq(0x10), capture(control))).andReturn(true);
        expect(cpu.attachDevice(anyInt(), anyObject())).andReturn(true).times(7);
        cpu.addPassedCyclesListener(anyObject());

        createDevice(null).initialize();

        assertEquals(UART.TRANSMITTER_EMPTY, (byte) control.getValue().read(0x10));
        verify(cpu);
    }

    @Test(expected = PluginInitializationException.class)
    public void testTakenPortFailsInitialization() throws PluginInitializationException {
        settings.with(SioSettings.STATUS_PORTS, List.of(0x10L));
        expect(cpu.attachDevice(eq(0x10), anyObject())).andReturn(false);
        createDevice(terminal).initialize();
    }

    @Test(expected = PluginInitializationException.class)
    public void testPortOutOfRangeFailsInitialization() throws PluginInitializationException {
        settings.with(SioSettings.DATA_PORTS, List.of(0x100L));
        createDevice(terminal).initialize();
    }

    @Test(expected = PluginInitializationException.class)
    public void testInterruptVectorOutOfRangeFailsInitialization() throws PluginInitializationException {
        settings.with(SioSettings.OUTPUT_INTERRUPT_VECTOR, 8L);
        createDevice(terminal).initialize();
    }

    @Test(expected = PluginInitializationException.class)
    public void testTerminalWithOtherDataTypeFailsInitialization() throws PluginInitializationException {
        DeviceContext<?> device = createMock(DeviceContext.class);
        expect(device.getDataType()).andReturn((Class) Short.class).anyTimes();
        replay(device);
        createDevice(device).initialize();
    }
}
