/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.altair8800.frontpanel;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.cpu.intel8080.api.FrontPanelBus;
import org.easymock.Capture;
import org.junit.Before;
import org.junit.Test;

import static org.easymock.EasyMock.anyObject;
import static org.easymock.EasyMock.capture;
import static org.easymock.EasyMock.createMock;
import static org.easymock.EasyMock.eq;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.newCapture;
import static org.easymock.EasyMock.replay;
import static org.easymock.EasyMock.verify;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class DeviceImplTest {
    private Context8080 cpu;
    private DeviceImpl device;

    @Before
    public void setUp() throws Exception {
        cpu = createMock(Context8080.class);
        FrontPanelBus bus = createMock(FrontPanelBus.class); // nothing is captured until the window is open
        ContextPool pool = createMock(ContextPool.class);
        expect(pool.getOrThrow(Context8080.class)).andReturn(cpu);
        expect(pool.getOrThrow(FrontPanelBus.class)).andReturn(bus);
        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        replay(api, pool, bus);
        device = new DeviceImpl(0, api, new TestSettings());
    }

    @Test
    public void testDeviceIsAttachedToTheSensePort() throws Exception {
        Capture<DeviceContext<Byte>> attached = newCapture();
        expect(cpu.attachDevice(eq(0xFF), capture(attached))).andReturn(true);
        cpu.detachDevice(0xFF);
        replay(cpu);

        device.initialize();
        assertEquals(0, (byte) attached.getValue().read(0xFF));
        device.destroy();
        device.destroy();
        verify(cpu);
    }

    @Test
    public void testTakenSensePortStaysAttached() {
        expect(cpu.attachDevice(eq(0xFF), anyObject())).andReturn(false);
        replay(cpu);

        assertThrows(PluginInitializationException.class, device::initialize);
        device.destroy();
        verify(cpu);
    }

    @Test
    public void testCpuReadsUpperSwitchesAndPanelUsesLowerOnesAsData() {
        AddressSwitches switches = new AddressSwitches();
        switches.set(15, true);
        switches.set(8, true);
        switches.set(1, true);
        switches.set(0, true);
        switches.set(1, false);

        assertEquals((byte) 0x81, (byte) switches.read(0xFF));
        assertEquals(0x8101, switches.getAddress());
        assertEquals(1, switches.getData());
    }
}
