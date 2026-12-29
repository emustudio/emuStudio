/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88pio.api.PioContext;
import org.easymock.Capture;
import org.junit.Before;
import org.junit.Test;

import static org.easymock.EasyMock.anyInt;
import static org.easymock.EasyMock.anyObject;
import static org.easymock.EasyMock.aryEq;
import static org.easymock.EasyMock.capture;
import static org.easymock.EasyMock.createMock;
import static org.easymock.EasyMock.eq;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.newCapture;
import static org.easymock.EasyMock.replay;
import static org.easymock.EasyMock.verify;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

@SuppressWarnings({"unchecked", "rawtypes"})
public class DeviceImplTest {
    private final TestSettings settings = new TestSettings();
    private Context8080 cpu;
    private ContextPool pool;

    @Before
    public void setUp() throws PluginInitializationException {
        cpu = createMock(Context8080.class);
        pool = createMock(ContextPool.class);
        expect(pool.getOrThrow(Context8080.class)).andReturn(cpu).anyTimes();
    }

    private DeviceImpl createDevice() {
        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        replay(api, pool, cpu);
        return new DeviceImpl(0, api, settings);
    }

    @Test
    public void testFourPioIsTheDefaultBoard() throws PluginInitializationException {
        Capture<PioContext> context = newCapture();
        pool.register(eq(PioContext.class), capture(context));
        for (int port = 0xA0; port < 0xA8; port++) {
            expect(cpu.attachDevice(eq(port), anyObject())).andReturn(true);
            cpu.detachDevice(port);
        }
        cpu.signalInterrupt(aryEq(new byte[]{(byte) 0xFF}));

        DeviceImpl device = createDevice();
        device.initialize();
        assertEquals(4, context.getValue().getChannelCount());
        context.getValue().write(0xA0, (byte) 5);
        context.getValue().setControlLine1(0, false);

        device.destroy();
        verify(cpu, pool);
    }

    @Test
    public void testOriginalPioRegistersByteDevice() throws PluginInitializationException {
        settings.with(PioSettings.BOARD_TYPE, "88-PIO").with(PioSettings.INTERRUPT_VECTOR, 2L);
        Capture<DeviceContext> context = newCapture();
        Capture<DeviceContext<Byte>> ports = newCapture();
        pool.register(eq(DeviceContext.class), capture(context));
        expect(cpu.attachDevice(eq(4), capture(ports))).andReturn(true);
        expect(cpu.attachDevice(eq(5), anyObject())).andReturn(true);
        cpu.signalInterrupt(aryEq(new byte[]{(byte) 0xD7}));

        createDevice().initialize();
        ports.getValue().write(4, (byte) PioUnit.INPUT_READY);
        context.getValue().write(0, (byte) 'x');

        assertEquals('x', (byte) ports.getValue().read(5));
        verify(cpu, pool);
    }

    @Test
    public void testTakenPortFailsInitializationAndDestroyFreesOnlyOwnPorts() {
        pool.register(eq(PioContext.class), anyObject());
        expect(cpu.attachDevice(eq(0xA0), anyObject())).andReturn(true);
        expect(cpu.attachDevice(eq(0xA1), anyObject())).andReturn(false);
        cpu.detachDevice(0xA0);

        DeviceImpl device = createDevice();
        PluginInitializationException e = assertThrows(PluginInitializationException.class, device::initialize);
        assertTrue(e.getMessage(), e.getMessage().contains("0xA1"));
        device.destroy();
        verify(cpu);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testUnalignedBasePortOfFourPioIsRejected() {
        settings.with(PioSettings.BASE_PORT, 0xA4L);
        createDevice();
    }

    @Test(expected = IllegalArgumentException.class)
    public void testUnknownBoardIsRejected() {
        settings.with(PioSettings.BOARD_TYPE, "88-LPC");
        createDevice();
    }
}
