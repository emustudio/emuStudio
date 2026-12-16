/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import org.easymock.Capture;
import org.junit.Test;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class ZxSpectrumBusImplTest {
    private static final ModelProfile PROFILE = ModelProfile.ZX_SPECTRUM_48K;
    private static final int TEST_CPU_FREQUENCY_KHZ = 3_500;
    private static final int SCREEN_HEIGHT_PIXELS = PROFILE.screenHeightPixels;
    private static final int DISPLAY_LINE_TSTATES = PROFILE.displayLineTstates;
    private static final int DISPLAY_FRAME_TSTATES = PROFILE.displayFrameTstates;
    private static final int INTERRUPT_TSTATES = PROFILE.interruptTstates;
    private static final long FIRST_CONTENDED = PROFILE.firstContendedTstate;
    private static final long FIRST_FLOATING_BUS = PROFILE.firstFloatingBusTstate;

    @SuppressWarnings("unchecked")
    private static AbstractMemoryContext<Byte> memoryThatNotifiesOnWrite() {
        AbstractMemoryContext<Byte> memory = createMockBuilder(AbstractMemoryContext.class)
                .withConstructor().createMock();
        memory.write(anyInt(), anyByte());
        expectLastCall().andAnswer(() -> {
            memory.notifyMemoryContentChanged((int) getCurrentArguments()[0]);
            return null;
        }).anyTimes();
        replay(memory);
        return memory;
    }

    @Test
    public void testAllCpuPortsAreDispatchedAndDeferredDeviceIsRouted() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();

        DeviceContext<Integer, Integer> ula = new DeviceContext<Integer, Integer>() {
            @Override
            public Class<Integer> getReadType() {
                return Integer.class;
            }

            @Override
            public Class<Integer> getWriteType() {
                return Integer.class;
            }

            @Override
            public Integer readData(int portAddress) {
                return 0x5A;
            }

            @Override
            public void writeData(int portAddress, Integer data) {
                // no-op
            }

            @Override
            public String getName() {
                return "ULA";
            }
        };
        bus.attachDevice(0xFE, ula);
        bus.initialize(env.cpu, env.memory);

        assertEquals(256, env.cpuPortDispatchers.size());
        DeviceContext<Integer, Integer> portDispatcher = env.cpuPortDispatchers.get(0xFE);
        assertNotNull(portDispatcher);
        assertEquals((byte) 0x5A, portDispatcher.readData(0x7FFE).byteValue());

        verify(env.cpu, env.memory);
    }

    @Test
    public void sinclair128PagesRomRamAndScreenIndependentlyAndLocksUntilReset() {
        ModelProfile profile = ModelProfile.ZX_SPECTRUM_128K;
        TestEnvironment env = newTestEnvironment(profile);
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl(profile);
        byte[][] rom = new byte[2][0x4000];
        rom[0][0] = 0x10;
        rom[1][0] = 0x20;
        bus.initialize(env.cpu, env.memory, rom);
        DeviceContext<Integer, Integer> paging = env.cpuPortDispatchers.get(0xFD);

        assertEquals(0x10, bus.peek(0).intValue());
        bus.write(0, (byte) 0x70);
        assertEquals(0x10, bus.peek(0).intValue());
        bus.write(0x4000, (byte) 0x15);
        bus.write(0x8000, (byte) 0x12);
        bus.write(0xC000, (byte) 0x10);
        paging.writeData(0x7FFD, 0x10 | 5);
        assertEquals(0x20, bus.peek(0).intValue());
        assertEquals(0x15, bus.peek(0xC000).intValue());
        assertEquals(0x12, bus.peek(0x8000).intValue());

        paging.writeData(0x3FFD, 0x18 | 7); // A15 and A1 are both low.
        bus.write(0xC000, (byte) 0x17);
        assertEquals(0x15, bus.peek(0x4000).intValue());
        assertEquals(0x17, bus.readScreenMemory(0x4000));
        paging.writeData(0x7FFD, 0x20 | 2);
        paging.writeData(0x7FFD, 7);
        assertEquals(0x10, bus.peek(0).intValue());
        assertEquals(0x12, bus.peek(0xC000).intValue());
        assertEquals(0x15, bus.readScreenMemory(0x4000));
        bus.reset();
        assertEquals(0x10, bus.peek(0xC000).intValue());
        paging.writeData(0x7FFD, 7);
        assertEquals(0x17, bus.peek(0xC000).intValue());
        verify(env.cpu, env.memory);
    }

    @Test
    public void sinclair128ContentionFollowsTheMappedBankAndFrame() {
        ModelProfile profile = ModelProfile.ZX_SPECTRUM_128K;
        TestEnvironment env = newTestEnvironment(profile);
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl(profile);
        bus.initialize(env.cpu, env.memory, new byte[2][0x4000]);

        assertEquals(70908, profile.displayFrameTstates);
        assertEquals(36, profile.interruptTstates);
        bus.passedCycles(profile.displayFrameTstates + profile.firstContendedTstate);
        bus.read(0xC000);
        bus.read(0x8000);
        assertEquals(0, env.addedCycles.get());
        bus.read(0x4000);
        assertEquals(6, env.addedCycles.get());

        bus.reset();
        env.cpuPortDispatchers.get(0xFD).writeData(0x7FFD, 3);
        bus.passedCycles(profile.firstContendedTstate);
        bus.read(0xC000);
        assertEquals(12, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    @Test
    public void amstradPagesAllFourRomsAndMapsRamIntoTheRomWindow() {
        ModelProfile profile = ModelProfile.ZX_SPECTRUM_PLUS_3;
        TestEnvironment env = newTestEnvironment(profile);
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl(profile);
        byte[][] rom = new byte[4][0x4000];
        for (int page = 0; page < rom.length; page++) {
            rom[page][0] = (byte) (0x10 + page);
        }
        bus.initialize(env.cpu, env.memory, rom);
        DeviceContext<Integer, Integer> paging = env.cpuPortDispatchers.get(0xFD);

        assertEquals(0x10, bus.peek(0).intValue());
        paging.writeData(0x7FFD, 0x10);
        assertEquals(0x11, bus.peek(0).intValue());
        paging.writeData(0x1FFD, 4);
        assertEquals(0x13, bus.peek(0).intValue());
        paging.writeData(0x7FFD, 4);
        assertEquals(0x12, bus.peek(0).intValue());
        bus.write(0xC000, (byte) 0x44);
        paging.writeData(0x1FFD, 3);
        assertEquals(0x44, bus.peek(0).intValue());
        bus.write(0, (byte) 0x45);
        assertFalse(bus.isPagingLocked());
        paging.writeData(0x7FFD, 0x20 | 4);
        assertTrue(bus.isPagingLocked());
        paging.writeData(0x1FFD, 0);
        assertEquals(0x45, bus.peek(0).intValue());
        assertEquals(0xFE, paging.readData(0x0FFD).intValue());
        bus.reset();
        assertFalse(bus.isPagingLocked());
        assertEquals(0x10, bus.peek(0).intValue());
        verify(env.cpu, env.memory);
    }

    @Test
    public void gamaParallelPortCSelectsTheUpper32KAndLeavesScreenShared() {
        ModelProfile profile = ModelProfile.DIDAKTIK_GAMA_89;
        TestEnvironment env = newTestEnvironment(profile);
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl(profile);
        bus.initialize(env.cpu, env.memory, new byte[1][0x4000]);
        DeviceContext<Integer, Integer> control = env.cpuPortDispatchers.get(0x7F);

        control.writeData(0x7F, 0x92); // A and B input, C output.
        bus.write(0x4000, (byte) 0x15);
        bus.write(0x8000, (byte) 0x12);
        bus.write(0xC000, (byte) 0x10);
        control.writeData(0x7F, 1); // Set PC0.
        bus.write(0x8000, (byte) 0x16);
        bus.write(0xC000, (byte) 0x14);
        assertEquals(0x15, bus.readScreenMemory(0x4000));
        control.writeData(0x7F, 0); // Clear PC0.
        assertEquals(0x12, bus.peek(0x8000).intValue());
        assertEquals(0x10, bus.peek(0xC000).intValue());
        env.cpuPortDispatchers.get(0x5F).writeData(0x5F, 1);
        assertEquals(0x16, bus.peek(0x8000).intValue());
        assertEquals(0x14, bus.peek(0xC000).intValue());
        bus.setJoystickInput(1, 0x11);
        assertEquals(0x11, env.cpuPortDispatchers.get(0x1F).readData(0x1F).intValue());
        bus.setJoystickInput(1, -1);
        assertEquals(0xFF, env.cpuPortDispatchers.get(0x1F).readData(0x1F).intValue());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testSharedReadsCombineBothDevicesOnlyAtTheMatchingAddress() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        DeviceContext<Integer, Integer> ula = createMock(DeviceContext.class);
        DeviceContext<Integer, Integer> ay = createMock(DeviceContext.class);
        int sharedPort = 0xC000;
        int ulaOnlyPort = 0x4000;
        int unclaimedPort = 0x8000;
        expect(ula.canRead(sharedPort)).andReturn(true);
        expect(ula.canRead(ulaOnlyPort)).andReturn(true);
        expect(ula.canRead(unclaimedPort)).andReturn(false);
        expect(ula.readData(sharedPort)).andReturn(0xBF);
        expect(ula.readData(ulaOnlyPort)).andReturn(0xBE);
        expect(ay.readData(sharedPort)).andReturn(0xE5);
        expect(ay.canRead(sharedPort)).andReturn(true);
        expect(ay.canRead(ulaOnlyPort)).andReturn(false);
        expect(ay.canRead(unclaimedPort)).andReturn(false);
        replay(ula, ay);
        bus.attachDevice(0, ay);
        bus.attachDevice(0, ula);
        bus.initialize(env.cpu, env.memory);
        DeviceContext<Integer, Integer> dispatcher = env.cpuPortDispatchers.get(0);

        byte sharedRead = dispatcher.readData(sharedPort).byteValue();
        byte ulaOnlyRead = dispatcher.readData(ulaOnlyPort).byteValue();

        assertEquals((byte) 0xA5, sharedRead);
        assertEquals((byte) 0xBE, ulaOnlyRead);
        assertEquals(0xFF, dispatcher.readData(unclaimedPort).intValue());
        verify(ula, ay, env.cpu, env.memory);
    }

    @Test
    public void testSharedWritesReachBothDevicesOnlyAtTheMatchingAddress() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        DeviceContext<Integer, Integer> ula = createMock(DeviceContext.class);
        DeviceContext<Integer, Integer> ay = createMock(DeviceContext.class);
        int sharedPort = 0xC000;
        int ulaOnlyPort = 0x4000;
        int sharedValue = 0xF5;
        int ulaOnlyValue = 0x31;
        expect(ula.canWrite(sharedPort)).andReturn(true);
        expect(ula.canWrite(ulaOnlyPort)).andReturn(true);
        ula.writeData(sharedPort, sharedValue);
        ay.writeData(sharedPort, sharedValue);
        ula.writeData(ulaOnlyPort, ulaOnlyValue);
        expect(ay.canWrite(sharedPort)).andReturn(true);
        expect(ay.canWrite(ulaOnlyPort)).andReturn(false);
        replay(ula, ay);
        bus.attachDevice(0, ay);
        bus.attachDevice(0, ula);
        bus.initialize(env.cpu, env.memory);
        DeviceContext<Integer, Integer> dispatcher = env.cpuPortDispatchers.get(0);

        dispatcher.writeData(sharedPort, sharedValue);
        dispatcher.writeData(ulaOnlyPort, ulaOnlyValue);

        verify(ula, ay, env.cpu, env.memory);
    }

    @Test
    public void testDetachingTheAyTwiceLeavesTheUlaAttached() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        DeviceContext<Integer, Integer> ula = createMock(DeviceContext.class);
        DeviceContext<Integer, Integer> ay = createMock(DeviceContext.class);
        int sharedPort = 0xC000;
        expect(ula.canRead(sharedPort)).andReturn(true);
        expect(ula.readData(sharedPort)).andReturn(0xBF);
        replay(ula, ay);
        bus.attachDevice(0, ay);
        bus.attachDevice(0, ula);
        bus.initialize(env.cpu, env.memory);
        DeviceContext<Integer, Integer> dispatcher = env.cpuPortDispatchers.get(0);

        bus.detachDevice(0, ay);
        bus.detachDevice(0, ay);
        byte remainingRead = dispatcher.readData(sharedPort).byteValue();

        assertEquals((byte) 0xBF, remainingRead);
        verify(ula, ay, env.cpu, env.memory);
    }

    @Test
    public void testContendedInAddsCyclesEvenOnUnattachedPorts() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        env.memoryValues.put(0x4000, (byte) 0x12);
        bus.passedCycles(FIRST_CONTENDED);
        byte value = env.cpuPortDispatchers.get(0xFF).readData(0x40FF).byteValue();

        assertEquals((byte) 0xFF, value);
        assertEquals(12L, env.addedCycles.get());

        verify(env.cpu, env.memory);
    }

    @Test
    public void testContendedInDoesNotDoubleCountWaitStatesWhenSamplingFloatingBus() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        // With real cpu.addCycles() propagation, a buggy implementation would sample at
        // FIRST_CONTENDED + 12 + 3 + 12 and see the later driven byte at 0x4006.
        env.memoryValues.put(0x4006, (byte) 0x66);
        bus.passedCycles(FIRST_CONTENDED);
        byte value = env.cpuPortDispatchers.get(0xFF).readData(0x40FF).byteValue();

        assertEquals((byte) 0xFF, value);
        assertEquals(12L, env.addedCycles.get());

        verify(env.cpu, env.memory);
    }

    @Test
    public void testFloatingBusReturnsScreenAndAttributeBytes() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        env.memoryValues.put(0x4000, (byte) 0x12);
        env.memoryValues.put(0x5800, (byte) 0x34);
        env.memoryValues.put(0x4001, (byte) 0x56);
        env.memoryValues.put(0x5801, (byte) 0x78);
        env.memoryValues.put(0x4100, (byte) 0x9A);

        DeviceContext<Integer, Integer> portDispatcher = env.cpuPortDispatchers.get(0xFF);
        // Port reads sample floating bus after three non-contented I/O T-states.
        bus.passedCycles(FIRST_FLOATING_BUS - 3);
        assertEquals((byte) 0x12, portDispatcher.readData(0x00FF).byteValue());
        bus.passedCycles(1);
        assertEquals((byte) 0x34, portDispatcher.readData(0x00FF).byteValue());
        bus.passedCycles(1);
        assertEquals((byte) 0x56, portDispatcher.readData(0x00FF).byteValue());
        bus.passedCycles(1);
        assertEquals((byte) 0x78, portDispatcher.readData(0x00FF).byteValue());
        bus.passedCycles(1);
        assertEquals((byte) 0xFF, portDispatcher.readData(0x00FF).byteValue());

        // On the next raster line, the attribute byte is the same for the first eight pixel lines.
        bus.passedCycles(DISPLAY_LINE_TSTATES - 4);
        assertEquals((byte) 0x9A, portDispatcher.readData(0x00FF).byteValue());
        bus.passedCycles(1);
        assertEquals((byte) 0x34, portDispatcher.readData(0x00FF).byteValue());

        verify(env.cpu, env.memory);
    }

    // ========== Memory contention tests ==========

    @Test
    public void testBusExposesReadOnlyCpuFrequency() {
        TestEnvironment env = new TestEnvironment();

        ContextZ80 cpu = createStrictMock(ContextZ80.class);
        cpu.setInterruptDuration(INTERRUPT_TSTATES);
        expectLastCall().once();
        expect(cpu.attachDevice(anyInt(), anyObject(DeviceContext.class))).andAnswer(() -> {
            Object[] args = getCurrentArguments();
            env.cpuPortDispatchers.put((Integer) args[0], (DeviceContext<Integer, Integer>) args[1]);
            return true;
        }).times(256);
        cpu.addPassedCyclesListener(anyObject(CPUContext.PassedCyclesListener.class));
        expectLastCall().once();
        cpu.addM1FetchListener(anyObject());
        expectLastCall().once();
        expect(cpu.getCPUFrequency()).andReturn(TEST_CPU_FREQUENCY_KHZ).once();

        MemoryContext<Byte> memory = createNiceMock(MemoryContext.class);

        replay(cpu, memory);

        env.cpu = cpu;
        env.memory = memory;

        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        assertThrows(UnsupportedOperationException.class, () -> bus.setCPUFrequency(4000));
        assertEquals(TEST_CPU_FREQUENCY_KHZ, bus.getCPUFrequency());

        verify(env.cpu, env.memory);
    }

    @Test
    public void testReadContendedMemoryAddsCycles() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        // Move to first contended cycle (delay = 6)
        bus.passedCycles(FIRST_CONTENDED);

        bus.read(0x4000);

        assertEquals(6L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testReadNonContendedMemoryDoesNotAddCycles() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(FIRST_CONTENDED);

        // Below 0x4000 - not contended
        bus.read(0x3FFF);
        // At or above 0x8000 - not contended
        bus.read(0x8000);

        assertEquals(0L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testReadContendedMemoryNoCyclesOutsideContentionWindow() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        // At cycle 0 (top border) - no contention
        bus.read(0x4000);

        assertEquals(0L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testReadArrayContendedMemoryAddsCycles() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(FIRST_CONTENDED);

        bus.read(0x5000, 4);

        assertEquals(6L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testWriteContendedMemoryAddsCycles() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(FIRST_CONTENDED);

        bus.write(0x4000, (byte) 0x42);

        assertEquals(6L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testWriteArrayContendedMemoryAddsCycles() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(FIRST_CONTENDED);

        bus.write(0x6000, new Byte[]{0x01, 0x02}, 2);

        assertEquals(6L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testWriteNonContendedMemoryDoesNotAddCycles() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(FIRST_CONTENDED);

        bus.write(0x0000, (byte) 0x42);
        bus.write(0xC000, (byte) 0x42);

        assertEquals(0L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testPassiveContendedMemoryCycleAddsOnlyDelay() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(FIRST_CONTENDED);
        bus.passedCycles(0x4000, 1);

        assertEquals(6L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testPassiveNonContendedMemoryCyclesAddNoDelay() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(FIRST_CONTENDED);
        bus.passedCycles(0x0000, 5);

        assertEquals(0L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    // ========== Non-contended memory access tests ==========

    @Test
    public void testMemoryContentionDelayDecreasesAcrossPattern() {
        // Pattern: 6,5,4,3,2,1,0,0 repeating every 8 cycles
        long[] expectedDelays = {6, 5, 4, 3, 2, 1, 0, 0, 6};

        for (int offset = 0; offset < expectedDelays.length; offset++) {
            TestEnvironment env = newTestEnvironment();
            ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
            bus.initialize(env.cpu, env.memory);

            bus.passedCycles(FIRST_CONTENDED + offset);
            bus.read(0x4000);

            assertEquals(expectedDelays[offset], env.addedCycles.get());
            verify(env.cpu, env.memory);
        }
    }

    @Test
    public void testReadMemoryNotContendedBypassesContention() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        env.memoryValues.put(0x4000, (byte) 0xAB);
        bus.passedCycles(FIRST_CONTENDED);

        byte value = bus.readMemoryNotContended(0x4000);

        assertEquals((byte) 0xAB, value);
        assertEquals(0L, env.addedCycles.get()); // No contention cycles added
        verify(env.cpu, env.memory);
    }

    @Test
    public void peekReturnsTheContendedByteWithoutAddingGuestCycles() {
        int contendedAddress = 0x4000;
        byte storedByte = (byte) 0xAB;
        TestEnvironment env = newTestEnvironment();
        env.memoryValues.put(contendedAddress, storedByte);
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);
        bus.passedCycles(FIRST_CONTENDED);

        byte inspectedByte = bus.peek(contendedAddress);
        long inspectionCycles = env.addedCycles.get();
        byte guestByte = bus.read(contendedAddress);

        assertEquals(storedByte, inspectedByte);
        assertEquals("Inspection must leave guest timing alone", 0L, inspectionCycles);
        assertEquals(storedByte, guestByte);
        assertEquals("A guest read at the same address incurs contention", 6L, env.addedCycles.get());
    }

    @Test
    public void backingMemoryEditsReachBusListenersUntilDisabledOrRemoved() {
        int editAddress = 0x4000;
        AbstractMemoryContext<Byte> backingMemory = memoryThatNotifiesOnWrite();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(newTestEnvironment().cpu, backingMemory);
        List<List<Integer>> changedRanges = new ArrayList<>();
        MemoryContext.MemoryListener listener = new MemoryContext.MemoryListener() {
            @Override
            public void memoryContentChanged(int from, int to) {
                changedRanges.add(List.of(from, to));
            }

            @Override
            public void memorySizeChanged() {
            }
        };
        bus.addMemoryListener(listener);

        backingMemory.write(editAddress, (byte) 0xCD);

        assertEquals(List.of(List.of(editAddress, editAddress)), changedRanges);

        // The bus controls whether subsequent backing edits are published.
        bus.setMemoryNotificationsEnabled(false);

        backingMemory.write(editAddress + 1, (byte) 0xEF);

        assertFalse(bus.areMemoryNotificationsEnabled());
        assertEquals(List.of(List.of(editAddress, editAddress)), changedRanges);

        // Verify that delivery resumes before testing listener removal.
        int resumedEditAddress = editAddress + 2;
        List<List<Integer>> deliveredRanges = List.of(
                List.of(editAddress, editAddress), List.of(resumedEditAddress, resumedEditAddress));
        bus.setMemoryNotificationsEnabled(true);

        backingMemory.write(resumedEditAddress, (byte) 0x12);

        assertTrue(bus.areMemoryNotificationsEnabled());
        assertEquals(deliveredRanges, changedRanges);

        bus.removeMemoryListener(listener);

        backingMemory.write(editAddress + 3, (byte) 0x34);

        assertEquals(deliveredRanges, changedRanges);
    }

    // ========== Bus data tests ==========

    @Test
    public void testWriteMemoryNotContendedBypassesContention() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(FIRST_CONTENDED);

        bus.writeMemoryNotContended(0x4000, (byte) 0xCD);

        assertEquals(0L, env.addedCycles.get()); // No contention cycles added
        verify(env.cpu, env.memory);
    }

    @Test
    public void testReadWriteBusData() {
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();

        bus.writeData(0, (byte) 0x42);
        assertEquals((byte) 0x42, bus.readData(0).byteValue());

        bus.writeData(0, (byte) 0x00);
        assertEquals((byte) 0x00, bus.readData(0).byteValue());

        bus.writeData(0, (byte) 0xFF);
        assertEquals((byte) 0xFF, bus.readData(0).byteValue());
    }

    @Test
    public void testReleaseTapeEarLineMakesBusReadIdleLow() {
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();

        bus.writeData(0, (byte) 0x01);
        assertEquals((byte) 0x01, bus.readData(0).byteValue());

        bus.releaseTapeEarLine();

        assertEquals((byte) 0x00, bus.readData(0).byteValue());
    }

    @Test
    public void testSignalNonMaskableInterruptDelegatesToCpu() {
        ContextZ80 cpu = createStrictMock(ContextZ80.class);
        cpu.setInterruptDuration(INTERRUPT_TSTATES);
        expectLastCall().once();
        expect(cpu.attachDevice(anyInt(), anyObject(DeviceContext.class))).andReturn(true).times(256);
        cpu.addPassedCyclesListener(anyObject(CPUContext.PassedCyclesListener.class));
        expectLastCall().once();
        cpu.addM1FetchListener(anyObject());
        expectLastCall().once();
        cpu.signalNonMaskableInterrupt();
        expectLastCall().once();

        MemoryContext<Byte> memory = createNiceMock(MemoryContext.class);
        replay(cpu, memory);

        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(cpu, memory);
        bus.signalNonMaskableInterrupt();

        verify(cpu, memory);
    }

    @Test
    public void testSignalInterruptDelegatesToCpu() {
        byte[] interruptData = new byte[]{(byte) 0xFF};
        ContextZ80 cpu = createStrictMock(ContextZ80.class);
        cpu.setInterruptDuration(INTERRUPT_TSTATES);
        expectLastCall().once();
        expect(cpu.attachDevice(anyInt(), anyObject(DeviceContext.class))).andReturn(true).times(256);
        cpu.addPassedCyclesListener(anyObject(CPUContext.PassedCyclesListener.class));
        expectLastCall().once();
        cpu.addM1FetchListener(anyObject());
        expectLastCall().once();
        cpu.signalInterrupt(aryEq(interruptData));
        expectLastCall().once();

        MemoryContext<Byte> memory = createNiceMock(MemoryContext.class);
        replay(cpu, memory);

        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(cpu, memory);
        bus.signalInterrupt(interruptData);

        verify(cpu, memory);
    }

    // ========== Port contention pattern tests ==========

    @Test
    public void testClearInterruptDelegatesToCpu() {
        ContextZ80 cpu = createStrictMock(ContextZ80.class);
        cpu.setInterruptDuration(INTERRUPT_TSTATES);
        expectLastCall().once();
        expect(cpu.attachDevice(anyInt(), anyObject(DeviceContext.class))).andReturn(true).times(256);
        cpu.addPassedCyclesListener(anyObject(CPUContext.PassedCyclesListener.class));
        expectLastCall().once();
        cpu.addM1FetchListener(anyObject());
        expectLastCall().once();
        cpu.clearInterrupt();
        expectLastCall().once();

        MemoryContext<Byte> memory = createNiceMock(MemoryContext.class);
        replay(cpu, memory);

        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(cpu, memory);
        bus.clearInterrupt();

        verify(cpu, memory);
    }

    @Test
    public void testContendedPortEvenLowBitPattern() {
        // High byte in 0x40-0x7F, low bit reset: C:1, C:3
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(FIRST_CONTENDED);
        // Port 0x40FE: high byte 0x40 (contended), low bit 0 (even)
        env.cpuPortDispatchers.get(0xFE).readData(0x40FE);

        // C:1 at FIRST_CONTENDED = 6, then three base I/O T-states resume at 14342 without more delay.
        assertEquals(6L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testContendedPortOddLowBitPattern() {
        // High byte in 0x40-0x7F, low bit set: C:1, C:1, C:1, C:1
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(FIRST_CONTENDED);
        // Port 0x40FF: high byte 0x40 (contended), low bit 1 (odd)
        env.cpuPortDispatchers.get(0xFF).readData(0x40FF);

        // Wait states advance the frame clock, so the four C:1 samples land at 14335, 14342, 14343, 14350.
        assertEquals(12L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testNonContendedPortEvenLowBitPattern() {
        // High byte NOT in 0x40-0x7F, low bit reset: N:1, C:3
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(FIRST_CONTENDED);
        // Port 0x00FE: high byte 0x00 (non-contended), low bit 0 (even)
        env.cpuPortDispatchers.get(0xFE).readData(0x00FE);

        // N:1 (no contention), then C:3 at FIRST_CONTENDED+1 = 5 => total 5
        assertEquals(5L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    // ========== Port write tests ==========

    @Test
    public void testNonContendedPortOddLowBitNoContention() {
        // High byte NOT in 0x40-0x7F, low bit set: N:4 (no contention at all)
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(FIRST_CONTENDED);
        // Port 0x00FF: high byte 0x00 (non-contended), low bit 1 (odd)
        env.cpuPortDispatchers.get(0xFF).readData(0x00FF);

        // No contention cycles added (just floating bus read, but no contention)
        assertEquals(0L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testPortWriteDispatchesToAttachedDevice() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();

        AtomicBoolean written = new AtomicBoolean(false);
        DeviceContext<Integer, Integer> device = new DeviceContext<Integer, Integer>() {
            @Override
            public Class<Integer> getReadType() {
                return Integer.class;
            }

            @Override
            public Class<Integer> getWriteType() {
                return Integer.class;
            }

            @Override
            public Integer readData(int portAddress) {
                return 0;
            }

            @Override
            public void writeData(int portAddress, Integer data) {
                assertEquals(0x00FE, portAddress);
                assertEquals(0x18, data.intValue());
                written.set(true);
            }

            @Override
            public String getName() {
                return "TestDevice";
            }
        };
        bus.attachDevice(0xFE, device);
        bus.initialize(env.cpu, env.memory);

        env.cpuPortDispatchers.get(0xFE).writeData(0x00FE, 0x18);

        assertTrue("Device write should have been called", written.get());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testPortWriteToUnattachedPortDoesNotThrow() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        // Write to port 0xAB which has no device - should not throw
        env.cpuPortDispatchers.get(0xAB).writeData(0x00AB, 0x42);

        verify(env.cpu, env.memory);
    }

    // ========== Device attachment tests ==========

    @Test
    public void testReadFromUnattachedPortOutsideFloatingBusReturnsFF() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        // At cycle 0 (in top border), floating bus should return 0xFF
        byte value = env.cpuPortDispatchers.get(0xFF).readData(0x00FF).byteValue();

        assertEquals((byte) 0xFF, value);
        verify(env.cpu, env.memory);
    }

    @Test(expected = NullPointerException.class)
    public void testAttachNullDeviceThrows() {
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.attachDevice(0xFE, null);
    }

    @Test
    public void testAttachingTheSameDeviceTwiceDispatchesOnlyOnce() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        DeviceContext<Integer, Integer> device = createMock(DeviceContext.class);
        expect(device.canWrite(0x12FE)).andReturn(true);
        device.writeData(0x12FE, 0x42);
        replay(device);

        bus.attachDevice(0xFE, device);
        bus.attachDevice(0x12FE, device);
        bus.initialize(env.cpu, env.memory);
        env.cpuPortDispatchers.get(0xFE).writeData(0x12FE, 0x42);

        verify(device, env.cpu, env.memory);
    }

    @Test
    public void testDetachingThePortClearsAllDevicesInTheSlot() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        DeviceContext<Integer, Integer> device1 = createDevice("Device1");
        DeviceContext<Integer, Integer> device2 = createDevice("Device2");

        bus.attachDevice(0xFE, device1);
        bus.attachDevice(0xFE, device2);
        assertEquals(0, env.cpuPortDispatchers.get(0xFE).readData(0x12FE).intValue());

        bus.detachDevice(0x12FE);

        assertEquals(0xFF, env.cpuPortDispatchers.get(0xFE).readData(0x12FE).intValue());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testAttachDeviceAfterInitialization() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        DeviceContext<Integer, Integer> device = new DeviceContext<Integer, Integer>() {
            @Override
            public Class<Integer> getReadType() {
                return Integer.class;
            }

            @Override
            public Class<Integer> getWriteType() {
                return Integer.class;
            }

            @Override
            public Integer readData(int portAddress) {
                return 0xBE;
            }

            @Override
            public void writeData(int portAddress, Integer data) {
            }

            @Override
            public String getName() {
                return "LateDevice";
            }
        };
        bus.attachDevice(0xAA, device);

        assertEquals((byte) 0xBE, env.cpuPortDispatchers.get(0xAA).readData(0x00AA).byteValue());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testAttachDeviceMasksPortTo8Bits() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();

        DeviceContext<Integer, Integer> device = new DeviceContext<Integer, Integer>() {
            @Override
            public Class<Integer> getReadType() {
                return Integer.class;
            }

            @Override
            public Class<Integer> getWriteType() {
                return Integer.class;
            }

            @Override
            public Integer readData(int portAddress) {
                return 0x77;
            }

            @Override
            public void writeData(int portAddress, Integer data) {
            }

            @Override
            public String getName() {
                return "MaskedDevice";
            }
        };
        // Port 0x1FE should be masked to 0xFE
        bus.attachDevice(0x1FE, device);
        bus.initialize(env.cpu, env.memory);

        assertEquals((byte) 0x77, env.cpuPortDispatchers.get(0xFE).readData(0x00FE).byteValue());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testAddPassedCyclesListenerBeforeInit() {
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        CPUContext.PassedCyclesListener listener = (cycles) -> {
        };

        bus.addPassedCyclesListener(listener);
        // initialize will call cpu.addPassedCyclesListener for the deferred one + for bus itself
        TestEnvironment env = newTestEnvironmentWithMultipleListeners(2);
        bus.initialize(env.cpu, env.memory);

        verify(env.cpu, env.memory);
    }

    @Test
    public void testRemovePassedCyclesListenerBeforeInit() {
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        CPUContext.PassedCyclesListener listener = (cycles) -> {
        };

        bus.addPassedCyclesListener(listener);
        bus.removePassedCyclesListener(listener);

        // After removal, only bus's own listener should be deferred
        TestEnvironment env = newTestEnvironment();
        bus.initialize(env.cpu, env.memory);

        verify(env.cpu, env.memory);
    }

    @Test
    public void testAddPassedCyclesListenerAfterInit() {
        CPUContext.PassedCyclesListener listener = (cycles) -> {
        };

        ContextZ80 cpu = createStrictMock(ContextZ80.class);
        cpu.setInterruptDuration(INTERRUPT_TSTATES);
        expectLastCall().once();
        expect(cpu.attachDevice(anyInt(), anyObject(DeviceContext.class))).andReturn(true).times(256);
        cpu.addPassedCyclesListener(anyObject(CPUContext.PassedCyclesListener.class));
        expectLastCall().once(); // bus itself
        cpu.addM1FetchListener(anyObject());
        expectLastCall().once();
        cpu.addPassedCyclesListener(listener);
        expectLastCall().once(); // our listener

        MemoryContext<Byte> memory = createNiceMock(MemoryContext.class);
        replay(cpu, memory);

        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(cpu, memory);
        bus.addPassedCyclesListener(listener);

        verify(cpu, memory);
    }

    // ========== Proxy method tests ==========

    @Test
    public void testRemovePassedCyclesListenerAfterInit() {
        CPUContext.PassedCyclesListener listener = (cycles) -> {
        };

        ContextZ80 cpu = createStrictMock(ContextZ80.class);
        cpu.setInterruptDuration(INTERRUPT_TSTATES);
        expectLastCall().once();
        expect(cpu.attachDevice(anyInt(), anyObject(DeviceContext.class))).andReturn(true).times(256);
        cpu.addPassedCyclesListener(anyObject(CPUContext.PassedCyclesListener.class));
        expectLastCall().once();
        cpu.addM1FetchListener(anyObject());
        expectLastCall().once();
        cpu.removePassedCyclesListener(listener);
        expectLastCall().once();

        MemoryContext<Byte> memory = createNiceMock(MemoryContext.class);
        replay(cpu, memory);

        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(cpu, memory);
        bus.removePassedCyclesListener(listener);

        verify(cpu, memory);
    }

    @Test
    public void testGetCellTypeClassReturnsByte() {
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        assertEquals(Byte.class, bus.getCellTypeClass());
    }

    @Test
    public void testGetNameReturnsByte() {
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        assertEquals("ZX-Spectrum Bus", bus.getName());
    }

    @Test
    public void testClearDelegatesToMemory() {
        ContextZ80 cpu = createNiceMock(ContextZ80.class);
        expect(cpu.attachDevice(anyInt(), anyObject(DeviceContext.class))).andReturn(true).anyTimes();

        MemoryContext<Byte> memory = createStrictMock(MemoryContext.class);
        memory.clear();
        expectLastCall().once();
        replay(cpu, memory);

        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(cpu, memory);
        bus.clear();

        verify(memory);
    }

    // ========== Frame cycle management tests ==========

    @Test
    public void testGetSizeDelegatesToMemory() {
        ContextZ80 cpu = createNiceMock(ContextZ80.class);
        expect(cpu.attachDevice(anyInt(), anyObject(DeviceContext.class))).andReturn(true).anyTimes();

        MemoryContext<Byte> memory = createNiceMock(MemoryContext.class);
        expect(memory.getSize()).andReturn(65536).once();
        replay(cpu, memory);

        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(cpu, memory);

        assertEquals(65536, bus.getSize());
        verify(memory);
    }

    @Test
    public void testDeviceResetRestartsMemoryAndPortContentionTiming() throws Exception {
        TestEnvironment env = newTestEnvironment();
        Capture<ZxSpectrumBus> registeredBus = newCapture();
        DeviceImpl device = newDevice(registeredBus);
        ZxSpectrumBusImpl bus = (ZxSpectrumBusImpl) registeredBus.getValue();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(60_140);
        device.reset();
        bus.passedCycles(FIRST_CONTENDED);
        bus.read(0x4000);
        assertEquals(6L, env.addedCycles.get());

        device.reset();
        env.addedCycles.set(0);
        bus.passedCycles(FIRST_CONTENDED);
        env.cpuPortDispatchers.get(0xFF).readData(0x40FF);
        assertEquals(12L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testDeviceResetRestartsFloatingBusTiming() throws Exception {
        TestEnvironment env = newTestEnvironment();
        Capture<ZxSpectrumBus> registeredBus = newCapture();
        DeviceImpl device = newDevice(registeredBus);
        ZxSpectrumBusImpl bus = (ZxSpectrumBusImpl) registeredBus.getValue();
        bus.initialize(env.cpu, env.memory);
        env.memoryValues.put(0x4000, (byte) 0x42);

        bus.passedCycles(60_140);
        device.reset();
        bus.passedCycles(FIRST_FLOATING_BUS - 3);
        assertEquals((byte) 0x42, env.cpuPortDispatchers.get(0xFF).readData(0x00FF).byteValue());
        verify(env.cpu, env.memory);
    }

    @Test
    public void testPassedCyclesWrapsAroundFrameTstates() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        // Advance one full frame + enough to reach FIRST_CONTENDED
        bus.passedCycles(DISPLAY_FRAME_TSTATES + FIRST_CONTENDED);

        // Should be equivalent to being at FIRST_CONTENDED in a new frame
        bus.read(0x4000);
        assertEquals(6L, env.addedCycles.get());

        verify(env.cpu, env.memory);
    }

    // ========== Floating bus edge-case tests ==========

    @Test
    public void testPassedCyclesMultipleFrames() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        // Advance several full frames
        bus.passedCycles(3L * DISPLAY_FRAME_TSTATES + FIRST_CONTENDED);

        bus.read(0x4000);
        assertEquals(6L, env.addedCycles.get());

        verify(env.cpu, env.memory);
    }

    @Test
    public void testFloatingBusReturnsFFBeforeScreenArea() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        // Position before FIRST_FLOATING_BUS (in top border)
        bus.passedCycles(100);
        byte value = env.cpuPortDispatchers.get(0xFF).readData(0x00FF).byteValue();
        assertEquals((byte) 0xFF, value);

        verify(env.cpu, env.memory);
    }

    @Test
    public void testFloatingBusReturnsFFAfterScreenArea() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        // Position after all 192 screen lines
        long afterScreen = FIRST_FLOATING_BUS + (long) SCREEN_HEIGHT_PIXELS * DISPLAY_LINE_TSTATES;
        bus.passedCycles(afterScreen - 3); // offset by IO_READ_SAMPLE_OFFSET
        byte value = env.cpuPortDispatchers.get(0xFF).readData(0x00FF).byteValue();
        assertEquals((byte) 0xFF, value);

        verify(env.cpu, env.memory);
    }

    // ========== Port dispatcher name test ==========

    @Test
    public void testFloatingBusReturnsFFDuringHorizontalRetrace() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        // Position at horizontal retrace part of first screen line (cycle 128+ within line)
        // SCREEN_FETCH_CYCLES = 128, so at offset 128 within a line, floating bus returns 0xFF
        long retracePos = FIRST_FLOATING_BUS + 128; // past fetch cycles in first line
        bus.passedCycles(retracePos - 3); // offset by IO_READ_SAMPLE_OFFSET
        byte value = env.cpuPortDispatchers.get(0xFF).readData(0x00FF).byteValue();
        assertEquals((byte) 0xFF, value);

        verify(env.cpu, env.memory);
    }

    // ========== Port contention with write ==========

    @Test
    public void testPortDispatcherHasName() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        DeviceContext<Integer, Integer> dispatcher = env.cpuPortDispatchers.get(0x00);
        assertNotNull(dispatcher.getName());
        assertFalse(dispatcher.getName().isEmpty());

        verify(env.cpu, env.memory);
    }

    @Test
    public void testContendedPortWriteAddsCycles() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(FIRST_CONTENDED);
        // Contended port write: high byte 0x40 (contended), low bit 0 (even) -> C:1, C:3
        env.cpuPortDispatchers.get(0xFE).writeData(0x40FE, 0x00);

        assertEquals(6L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    // ========== Helper methods ==========

    @Test
    public void testNonContendedPortWriteOddLowBitNoContention() {
        TestEnvironment env = newTestEnvironment();
        ZxSpectrumBusImpl bus = new ZxSpectrumBusImpl();
        bus.initialize(env.cpu, env.memory);

        bus.passedCycles(FIRST_CONTENDED);
        // Non-contended port, odd low bit: N:4 - no contention
        env.cpuPortDispatchers.get(0xFF).writeData(0x00FF, 0x00);

        assertEquals(0L, env.addedCycles.get());
        verify(env.cpu, env.memory);
    }

    private DeviceContext<Integer, Integer> createDevice(String name) {
        return new DeviceContext<Integer, Integer>() {
            @Override
            public Class<Integer> getReadType() {
                return Integer.class;
            }

            @Override
            public Class<Integer> getWriteType() {
                return Integer.class;
            }

            @Override
            public Integer readData(int portAddress) {
                return 0;
            }

            @Override
            public void writeData(int portAddress, Integer data) {
            }

            @Override
            public String getName() {
                return name;
            }
        };
    }

    private TestEnvironment newTestEnvironment() {
        return newTestEnvironment(PROFILE);
    }

    private TestEnvironment newTestEnvironment(ModelProfile profile) {
        TestEnvironment env = new TestEnvironment();

        ContextZ80 cpu = createStrictMock(ContextZ80.class);
        cpu.setInterruptDuration(profile.interruptTstates);
        expectLastCall().once();
        expect(cpu.attachDevice(anyInt(), anyObject(DeviceContext.class))).andAnswer(() -> {
            Object[] args = getCurrentArguments();
            env.cpuPortDispatchers.put((Integer) args[0], (DeviceContext<Integer, Integer>) args[1]);
            return true;
        }).times(256);
        cpu.addPassedCyclesListener(anyObject(CPUContext.PassedCyclesListener.class));
        expectLastCall().andAnswer(() -> {
            env.passedCyclesListeners.add((CPUContext.PassedCyclesListener) getCurrentArguments()[0]);
            return null;
        }).once();
        cpu.addM1FetchListener(anyObject());
        expectLastCall().once();
        cpu.addCycles(anyLong());
        expectLastCall().andAnswer(() -> {
            long cycles = (Long) getCurrentArguments()[0];
            env.addedCycles.addAndGet(cycles);
            for (CPUContext.PassedCyclesListener listener : env.passedCyclesListeners) {
                listener.passedCycles(cycles);
            }
            return null;
        }).anyTimes();

        MemoryContext<Byte> memory = createNiceMock(MemoryContext.class);
        expect(memory.peek(anyInt())).andAnswer(() -> env.memoryValues.getOrDefault((Integer) getCurrentArguments()[0], (byte) 0xFF)).anyTimes();
        memory.write(anyInt(), anyByte());
        expectLastCall().andAnswer(() -> {
            env.memoryValues.put((Integer) getCurrentArguments()[0], (Byte) getCurrentArguments()[1]);
            return null;
        }).anyTimes();
        expect(memory.read(anyInt())).andAnswer(() -> {
            int address = ((Integer) getCurrentArguments()[0]) & 0xFFFF;
            Byte value = env.memoryValues.get(address);
            return value != null ? value : (byte) 0xFF;
        }).anyTimes();

        replay(cpu, memory);
        env.cpu = cpu;
        env.memory = memory;
        return env;
    }

    private DeviceImpl newDevice(Capture<ZxSpectrumBus> registeredBus) throws Exception {
        ContextPool pool = createNiceMock(ContextPool.class);
        pool.register(eq(0L), capture(registeredBus), eq(ZxSpectrumBus.class));
        expectLastCall().once();
        ApplicationApi application = createNiceMock(ApplicationApi.class);
        expect(application.getContextPool()).andStubReturn(pool);
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getString("model")).andStubReturn(Optional.of(ModelProfile.DEFAULT.name()));
        replay(pool, application, settings);
        DeviceImpl device = new DeviceImpl(0L, application, settings);
        verify(pool);
        return device;
    }

    private TestEnvironment newTestEnvironmentWithMultipleListeners(int expectedListenerCalls) {
        TestEnvironment env = new TestEnvironment();

        ContextZ80 cpu = createStrictMock(ContextZ80.class);
        cpu.setInterruptDuration(INTERRUPT_TSTATES);
        expectLastCall().once();
        expect(cpu.attachDevice(anyInt(), anyObject(DeviceContext.class))).andAnswer(() -> {
            Object[] args = getCurrentArguments();
            env.cpuPortDispatchers.put((Integer) args[0], (DeviceContext<Integer, Integer>) args[1]);
            return true;
        }).times(256);
        cpu.addPassedCyclesListener(anyObject(CPUContext.PassedCyclesListener.class));
        expectLastCall().andAnswer(() -> {
            env.passedCyclesListeners.add((CPUContext.PassedCyclesListener) getCurrentArguments()[0]);
            return null;
        }).times(expectedListenerCalls);
        cpu.addM1FetchListener(anyObject());
        expectLastCall().once();
        cpu.addCycles(anyLong());
        expectLastCall().andAnswer(() -> {
            long cycles = (Long) getCurrentArguments()[0];
            env.addedCycles.addAndGet(cycles);
            for (CPUContext.PassedCyclesListener listener : env.passedCyclesListeners) {
                listener.passedCycles(cycles);
            }
            return null;
        }).anyTimes();

        MemoryContext<Byte> memory = createNiceMock(MemoryContext.class);
        expect(memory.peek(anyInt())).andAnswer(() -> env.memoryValues.getOrDefault(((Integer) getCurrentArguments()[0]) & 0xFFFF, (byte) 0xFF)).anyTimes();
        expect(memory.read(anyInt())).andAnswer(() -> {
            int address = ((Integer) getCurrentArguments()[0]) & 0xFFFF;
            Byte value = env.memoryValues.get(address);
            return value != null ? value : (byte) 0xFF;
        }).anyTimes();

        replay(cpu, memory);
        env.cpu = cpu;
        env.memory = memory;
        return env;
    }

    private static class TestEnvironment {
        private final Map<Integer, DeviceContext<Integer, Integer>> cpuPortDispatchers = new HashMap<>();
        private final Map<Integer, Byte> memoryValues = new HashMap<>();
        private final Set<CPUContext.PassedCyclesListener> passedCyclesListeners = new LinkedHashSet<>();
        private final AtomicLong addedCycles = new AtomicLong();

        private ContextZ80 cpu;
        private MemoryContext<Byte> memory;
    }
}
