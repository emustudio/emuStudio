/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88tap.api.PaperTapeContext;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import org.easymock.Capture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.TimeZone;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    private static final int RESET_PTR = 3;
    private static final int ATTACH_PTR = 4;
    private static final int DETACH_PTR = 5;
    private static final int ATTACH_PTP = 16;
    private static final int DETACH_PTP = 17;

    private Context8080 cpu;
    private ByteMemoryContext memory;
    private Capture<DeviceContext<Byte>> port;
    private PaperTapeContext tape;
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
            expect(pool.get(PaperTapeContext.class)).andReturn(Optional.ofNullable(tape)).anyTimes();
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
    public void testTimerOfUnlimitedCpuUsesRealTime() throws Exception {
        Capture<PassedCyclesListener> listener = newCapture();
        expect(cpu.getTargetFrequencyKHz()).andReturn(Double.POSITIVE_INFINITY).anyTimes();
        expect(cpu.isPassedCyclesSupported()).andReturn(true).anyTimes();
        cpu.addPassedCyclesListener(capture(listener));
        cpu.signalInterrupt(anyObject());
        expectLastCall().once();
        initialize();

        command(23, 0xFF, 0xFF); // over a minute
        command(21);
        listener.getValue().passedCycles(1_000_000_000L);
        command(23, 1, 0);
        Thread.sleep(2);
        listener.getValue().passedCycles(1_000_000);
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

    @Test
    public void testSetClockZSDOSReadsWholeAddress() throws Exception {
        expectMemory(0x80F0, 0x30, 0x12, 0x25, 0x10, 0x20, 0x30);
        initialize();
        command(8, 0xF0, 0x80);
        verify(memory);
        command(7);
        assertEquals(0x30, read());
        assertEquals(0x12, read());
        assertEquals(0x25, read());
    }

    @Test
    public void testSetClockCPM3ReadsWholeAddressAndDays() throws Exception {
        expectMemory(0x80F0, 0xF0, 0xF0, 0x10, 0x20, 0x30);
        initialize();
        command(10, 0xF0, 0x80);
        verify(memory);
        command(9);
        assertEquals(0xF0, read());
        assertEquals(0xF0, read());
    }

    @Test
    public void testClocksKeepSetTimeInAnyTimeZone() throws Exception {
        TimeZone timeZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("GMT+5"));
        try {
            expectMemory(0x100, 0x30, 0x12, 0x25, 0x10, 0x20, 0x00);
            expectMemory(0x200, 0x01, 0x00, 0x10, 0x20, 0x00);
            initialize();
            command(8, 0x00, 0x01, 7);
            assertReads(0x30, 0x12, 0x25, 0x10, 0x20);
            command(6); // forget the seconds
            command(10, 0x00, 0x02, 9);
            assertReads(0x01, 0x00, 0x10, 0x20);
        } finally {
            TimeZone.setDefault(timeZone);
        }
    }

    @Test
    public void testInvalidTimeMovesToNextUnit() throws Exception {
        expectMemory(0x100, 0x30, 0x00, 0x32, 0x24, 0x60, 0x00); // December 2029 has 31 days
        expectMemory(0x200, 0x01, 0x00, 0x24, 0x60, 0x00);
        initialize();
        command(8, 0x00, 0x01, 7);
        assertReads(0x30, 0x01, 0x02, 0x01, 0x00);
        command(6);
        command(10, 0x00, 0x02, 9);
        assertReads(0x02, 0x00, 0x01, 0x00);
    }

    @Test
    public void testSelectBank() throws Exception {
        expect(memory.getBanksCount()).andReturn(200).anyTimes();
        memory.selectBank(199);
        expectLastCall().once();
        memory.selectBank(not(eq(199)));
        expectLastCall().andThrow(new IndexOutOfBoundsException()).anyTimes();
        initialize();
        command(12, 199, 12, 200);
        verify(memory);
    }

    @Test
    public void testUnfinishedInterruptCommandIsForgottenOnReset() throws Exception {
        cpu.signalInterrupt(aryEq(new byte[]{(byte) 0xCF}));
        expectLastCall().once();
        initialize();
        command(33, 1);
        device.reset();
        command(33, 1, 0xCF);
        verify(cpu);
    }

    @Test
    public void testAttachTapeUsesCpmCommandLineAndReportsResult() throws Exception {
        expectMemory(0x80, 5, ' ', 'A', '.', 'P', 'T');
        tape = createMock(PaperTapeContext.class);
        tape.attachReader(Path.of("A.PT"));
        expectLastCall().once();
        tape.attachPunch(Path.of("A.PT"));
        expectLastCall().andThrow(new IOException("in the reader"));
        tape.rewindReader();
        tape.detachReader();
        tape.detachPunch();
        replay(tape);
        initialize();

        command(ATTACH_PTR);
        assertEquals(0, read());
        command(ATTACH_PTP);
        assertEquals(1, read());
        command(RESET_PTR, DETACH_PTR, DETACH_PTP);
        verify(tape);
    }

    @Test
    public void testAttachTapeFailsWithoutTapeDevice() throws Exception {
        initialize();
        command(ATTACH_PTR);
        assertEquals(1, read());
        command(DETACH_PTR);
    }

    private void assertReads(int... bytes) {
        for (int expected : bytes) {
            assertEquals(expected, read());
        }
    }

    private void expectMemory(int address, int... data) {
        for (int i = 0; i < data.length; i++) {
            expect(memory.read(address + i)).andReturn((byte) data[i]).atLeastOnce();
        }
    }
}
