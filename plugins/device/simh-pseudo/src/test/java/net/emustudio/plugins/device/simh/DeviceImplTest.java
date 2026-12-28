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
package net.emustudio.plugins.device.simh;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import org.easymock.Capture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    private Context8080 cpu;
    private ByteMemoryContext memory;
    private Capture<DeviceContext<Byte>> port;
    private DeviceImpl device;

    @Before
    public void setUp() {
        port = newCapture();
        cpu = createNiceMock(Context8080.class);
        memory = createNiceMock(ByteMemoryContext.class);
    }

    @After
    public void tearDown() {
        if (device != null) {
            device.destroy();
        }
    }

    private DeviceImpl createDevice() {
        ContextPool pool = createMock(ContextPool.class);
        try {
            expect(pool.getOrThrow(Context8080.class)).andReturn(cpu).anyTimes();
            expect(pool.getOrThrow(ByteMemoryContext.class)).andReturn(memory).anyTimes();
        } catch (PluginInitializationException e) {
            throw new AssertionError(e);
        }
        replay(pool);
        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        replay(api);
        return new DeviceImpl(0L, api, createMock(PluginSettings.class));
    }

    private void initialize() throws PluginInitializationException {
        expect(cpu.attachDevice(eq(DeviceImpl.PORT), capture(port))).andReturn(true).once();
        replay(cpu, memory);
        device = createDevice();
        device.initialize();
    }

    private void command(int... bytes) {
        for (int b : bytes) {
            port.getValue().write(DeviceImpl.PORT, (byte) b);
        }
    }

    private int read() {
        return port.getValue().read(DeviceImpl.PORT) & 0xFF;
    }

    @Test
    public void testDescriptorIsFromTheBuild() {
        DeviceImpl device = createDevice();
        assertFalse(device.getDescriptor().getVersion().contains("@"));
        assertFalse(device.isGuiSupported());
    }

    @Test
    public void testInitializeAttachesPort() throws Exception {
        initialize();
        assertEquals(Byte.class, port.getValue().getDataType());
        assertTrue(port.getValue().canRead());
        assertTrue(port.getValue().canWrite());
    }

    @Test(expected = PluginInitializationException.class)
    public void testInitializeFailsIfPortIsTaken() throws Exception {
        expect(cpu.attachDevice(eq(DeviceImpl.PORT), anyObject())).andReturn(false).once();
        replay(cpu, memory);
        createDevice().initialize();
    }

    @Test
    public void testDestroyDetachesPort() throws Exception {
        expect(cpu.attachDevice(eq(DeviceImpl.PORT), capture(port))).andReturn(true).once();
        cpu.detachDevice(DeviceImpl.PORT);
        expectLastCall().once();
        replay(cpu, memory);
        DeviceImpl device = createDevice();
        device.initialize();
        device.destroy();
        verify(cpu);
    }

    @Test
    public void testSimhVersion() throws Exception {
        initialize();
        command(6);
        StringBuilder version = new StringBuilder();
        for (int c = read(); c != 0; c = read()) {
            version.append((char) c);
        }
        assertEquals("SIMH004", version.toString());
    }

    @Test
    public void testCpuFrequencyIsTargetFrequency() throws Exception {
        expect(cpu.getTargetFrequencyKHz()).andReturn(4000.0).anyTimes();
        initialize();
        command(31);
        assertEquals(4000, read() | read() << 8);
    }

    @Test
    public void testSettingCpuFrequency() throws Exception {
        cpu.setTargetFrequencyKHz(10000);
        expectLastCall().once();
        cpu.setTargetFrequencyKHz(Double.POSITIVE_INFINITY);
        expectLastCall().once();
        initialize();
        command(32, 0x10, 0x27);
        command(32, 0, 0);
        verify(cpu);
    }

    @Test
    public void testUnlimitedCpuFrequencyIsZero() throws Exception {
        expect(cpu.getTargetFrequencyKHz()).andReturn(Double.POSITIVE_INFINITY).anyTimes();
        initialize();
        command(31);
        assertEquals(0, read());
        assertEquals(0, read());
    }

    @Test
    public void testRefusedCpuFrequencyDoesNotStopProgram() throws Exception {
        cpu.setTargetFrequencyKHz(1);
        expectLastCall().andThrow(new IllegalArgumentException("too slow"));
        initialize();
        command(32, 1, 0, 6);
        assertEquals('S', read());
    }

    @Test
    public void testTimerOfUnlimitedCpuUsesMeasuredFrequency() throws Exception {
        Capture<PassedCyclesListener> listener = newCapture();
        expect(cpu.getTargetFrequencyKHz()).andReturn(Double.POSITIVE_INFINITY).anyTimes();
        expect(cpu.getMeasuredFrequencyKHz()).andReturn(Double.NaN).once();
        expect(cpu.getMeasuredFrequencyKHz()).andReturn(5000.0).once();
        expect(cpu.isPassedCyclesSupported()).andReturn(true).anyTimes();
        cpu.addPassedCyclesListener(capture(listener));
        cpu.signalInterrupt(anyObject());
        expectLastCall().once();
        initialize();

        command(23, 1, 0);
        command(21);
        listener.getValue().passedCycles(4999);
        listener.getValue().passedCycles(1);
        verify(cpu);
    }

    @Test
    public void testTimerInterruptsCallHandlerAfterDelta() throws Exception {
        Capture<PassedCyclesListener> listener = newCapture();
        expect(cpu.getTargetFrequencyKHz()).andReturn(2000.0).anyTimes();
        expect(cpu.isPassedCyclesSupported()).andReturn(true).anyTimes();
        cpu.addPassedCyclesListener(capture(listener));
        expectLastCall().once();
        cpu.signalInterrupt(aryEq(new byte[]{(byte) 0xCD, 0x34, 0x12}));
        expectLastCall().once();
        cpu.removePassedCyclesListener(anyObject());
        expectLastCall().once();
        initialize();

        command(23, 1, 0); // timer delta 1 ms
        command(24, 0x34, 0x12); // handler address
        command(21); // start timer interrupts
        listener.getValue().passedCycles(1999);
        listener.getValue().passedCycles(1);
        command(22); // stop timer interrupts

        verify(cpu);
    }
}
