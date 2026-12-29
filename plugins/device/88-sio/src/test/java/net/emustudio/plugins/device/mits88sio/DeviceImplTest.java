/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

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

    @Test
    public void testPortOfBothChannelsIsReported() {
        settings.with(SioSettings.STATUS_PORTS, List.of(0x10L, 0x12L)).with(SioSettings.DATA_PORTS, List.of(0x11L, 0x12L));
        String message = assertThrows(PluginInitializationException.class, () -> new SioSettings(settings)).getMessage();
        assertTrue(message, message.contains("0x12"));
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

    @Test
    public void testConnectedDeviceIsNamedByDescriptorInItsJar() {
        assertEquals(Optional.of("Intel 8080 CPU"), DeviceImpl.findPluginTitle(Context8080.class));
        assertEquals(Optional.empty(), DeviceImpl.findPluginTitle(TerminalStub.class));
        assertEquals(Optional.empty(), DeviceImpl.findPluginTitle(String.class));
    }
}
