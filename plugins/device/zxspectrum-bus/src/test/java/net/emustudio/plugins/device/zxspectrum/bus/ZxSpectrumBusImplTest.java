/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus;

import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.PortDevice;
import net.emustudio.plugins.device.zxspectrum.bus.api.RomOverlay;
import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ZxSpectrumBusImplTest {
    private static final int FIRST_CONTENDED = ModelProfile.ZX_SPECTRUM_48K.firstContendedTstate;

    private final CpuStub cpu = new CpuStub(true);
    private MemoryContextImpl memory;
    private ZxSpectrumBusImpl bus;

    @Test
    public void testReadOfContendedMemoryWaitsForUla() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        cpu.passCycles(FIRST_CONTENDED);

        bus.read(0x4000);
        assertEquals(6, cpu.waitStates);
        assertEquals(FIRST_CONTENDED + 6 + 4, bus.getFrameCycle());

        bus.write(0x7FFF, (byte) 1); // 10 T-states later, which is 2 in the pattern 6, 5, 4, ...
        assertEquals(6 + 4, cpu.waitStates);
    }

    @Test
    public void testLateTimingDelaysContentionAndFloatingBus() throws Exception {
        bus = new ZxSpectrumBusImpl(ModelProfile.ZX_SPECTRUM_48K, true);
        initialize();
        bus.write(0x4000, new Byte[]{0x12});
        cpu.passCycles(FIRST_CONTENDED);
        bus.write(0x4000, (byte) 0x12);
        assertEquals("The first contended cycle is the next one", 0, cpu.waitStates);

        bus.reset();
        cpu.passCycles(FIRST_CONTENDED + 1);
        bus.write(0x4000, (byte) 0x12);
        assertEquals(6, cpu.waitStates);

        bus.reset();
        cpu.passCycles(FIRST_CONTENDED); // the port is read 3 cycles later
        assertEquals((byte) 0xFF, (byte) cpu.ports.get(0xFF).read(0x00FF));
        bus.reset();
        cpu.passCycles(FIRST_CONTENDED + 1);
        assertEquals((byte) 0x12, (byte) cpu.ports.get(0xFF).read(0x00FF));
    }

    @Test
    public void testNoWaitOutsideOfContendedMemoryAndTime() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        cpu.passCycles(FIRST_CONTENDED - 1);
        bus.write(0x4000, (byte) 1);
        bus.read(0x8000);
        bus.read(0);
        bus.read(0x4000, 10);
        bus.write(0x4000, new Byte[]{1, 2});
        bus.peek(0x4000);

        assertEquals(0, cpu.waitStates);
    }

    @Test
    public void testCyclesOfInstructionAreCountedOnce() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        List<Long> notifications = new ArrayList<>();
        bus.addPassedCyclesListener(notifications::add);
        bus.write(0x8000, new Byte[]{(byte) 0xDD, 0x34, 5}); // inc (ix+5)
        bus.read(0x8000);
        bus.read(0x8001);
        bus.read(0x8002);
        bus.read(0x9005);
        bus.write(0x9005, (byte) 1);
        cpu.passCycles(23);

        assertEquals(List.of(4L, 4L, 3L, 3L, 3L, 6L), notifications);
        assertEquals(23, bus.getFrameCycle());

        bus.read(0x8001);
        assertEquals("The next instruction starts with an opcode fetch", 27, bus.getFrameCycle());
    }

    @Test
    public void testOnlyPrefixesOfIndexedBitInstructionAreFetched() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        List<Long> notifications = new ArrayList<>();
        bus.addPassedCyclesListener(notifications::add);
        bus.write(0x8000, new Byte[]{(byte) 0xFD, (byte) 0xCB, (byte) 0xDD, (byte) 0xC6}); // set 0,(iy-35)
        for (int address = 0x8000; address < 0x8004; address++) {
            bus.read(address);
        }
        cpu.internalCyclesListener.internalCycles(0x8003, 2);
        bus.read(0x9000);
        cpu.internalCyclesListener.internalCycles(0x9000, 1);
        bus.write(0x9000, (byte) 1);
        cpu.passCycles(23);

        assertEquals(List.of(4L, 4L, 3L, 3L, 2L, 3L, 1L, 3L), notifications);
        assertEquals(23, bus.getFrameCycle());
    }

    @Test
    public void testEachInternalCycleWaitsForUla() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        assertEquals("Waits are 6, 0, 6, 0", 12, internalWaitStates(0x4000, 4));
        assertEquals(0, internalWaitStates(0x8000, 4));
    }

    @Test
    public void testAmstradDoesNotContendInternalCycles() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_PLUS_3, rom(0), rom(0), rom(0), rom(0));
        assertEquals(0, internalWaitStates(0x4000, 4));
        bus.read(0x4000);
        assertTrue(cpu.waitStates > 0);
    }

    @Test
    public void testAmstradContention() {
        int[] waits = {1, 0, 7, 6, 5, 4, 3, 2};
        ModelProfile profile = ModelProfile.ZX_SPECTRUM_PLUS_3;
        assertEquals(0, profile.getContention(14360));
        for (int i = 0; i < 129; i++) {
            assertEquals("T-state " + i, waits[i % 8], profile.getContention(14361 + i));
        }
        assertEquals(0, profile.getContention(14361 + 129));
        assertEquals(0, profile.getContention(14361 + 130));
        assertEquals(1, profile.getContention(14361 + profile.lineTstates));
    }

    @Test
    public void testRefreshOfContendedMemoryMakesSnow() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        fillScreen();
        int lineStart = 2 * ModelProfile.ZX_SPECTRUM_48K.lineTstates - 4;

        assertArrayEquals("Register R is the low part of the address", new int[]{0x25, 1, 2, 3}, snow(lineStart, 0x40A5));
        assertArrayEquals(new int[]{0, 1, 0x25, 3}, snow(lineStart + 8, 0x4025));
        assertArrayEquals("The previous column is repeated", new int[]{0, 0, 2, 3}, snow(lineStart + 2, 0x4025));
        for (int cycle : new int[]{-1, 1, 3, 4, 5, 6, 7}) {
            assertArrayEquals("Cycle " + cycle, new int[]{0, 1, 2, 3}, snow(lineStart + cycle, 0x4025));
        }
        assertArrayEquals("Other memory", new int[]{0, 1, 2, 3}, snow(lineStart, 0x8025));
    }

    @Test
    public void testSnowAppearsOnce() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        fillScreen();
        cpu.passCycles(FIRST_CONTENDED - 4);
        cpu.internalCyclesListener.refreshed(0x4025);
        assertEquals(0x2525, bus.fetchScreen(0, 0));
        assertEquals(0, bus.fetchScreen(0, 0));
    }

    @Test
    public void testSnowOfModelsWith128kB() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_128K, rom(0), rom(0));
        fillScreen();
        int lineStart = 2 * ModelProfile.ZX_SPECTRUM_128K.lineTstates - 4;
        assertArrayEquals(new int[]{0x25, 1, 2, 3}, snow(lineStart, 0x4025));
        assertArrayEquals("Bank 0 is not contended", new int[]{0, 1, 2, 3}, snow(lineStart, 0xC025));

        create(ModelProfile.ZX_SPECTRUM_PLUS_3, rom(0), rom(0), rom(0), rom(0));
        fillScreen();
        for (int cycle = 0; cycle < 8; cycle++) {
            assertArrayEquals(new int[]{0, 1, 2, 3}, snow(lineStart + cycle, 0x4025));
        }
    }

    private void fillScreen() {
        for (int address = 0x4000; address < 0x5B00; address++) {
            bus.write(address, new Byte[]{(byte) (address & 0x7F)});
        }
    }

    /**
     * Refreshes the memory and lets the ULA read the start of the third line.
     */
    private int[] snow(int cycle, int refreshAddress) {
        bus.reset();
        cpu.passCycles(bus.getProfile().firstContendedTstate + cycle);
        cpu.internalCyclesListener.refreshed(refreshAddress);
        int[] bytes = new int[4];
        for (int column = 0; column < bytes.length; column++) {
            int fetched = bus.fetchScreen(2, column);
            assertEquals("Attribute has the same column", fetched >>> 8, fetched & 0xFF);
            bytes[column] = fetched >>> 8;
        }
        return bytes;
    }

    private int internalWaitStates(int address, int cycles) {
        bus.reset();
        cpu.waitStates = 0;
        cpu.passCycles(bus.getProfile().firstContendedTstate);
        cpu.internalCyclesListener.internalCycles(address, cycles);
        assertEquals(bus.getProfile().firstContendedTstate + cpu.waitStates + cycles, bus.getFrameCycle());
        return cpu.waitStates;
    }

    @Test
    public void testInternalCyclesArePassedToListener() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        List<String> notifications = new ArrayList<>();
        bus.setInternalCyclesListener((address, cycles) -> notifications.add(address + ":" + cycles));
        cpu.internalCyclesListener.internalCycles(0x4000, 5);
        bus.setInternalCyclesListener(null);
        cpu.internalCyclesListener.internalCycles(0x4000, 5);
        assertEquals(List.of("16384:5"), notifications);
    }

    @Test
    public void testFrameCycleWrapsAndResetClearsIt() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        cpu.passCycles(3L * ModelProfile.ZX_SPECTRUM_48K.frameTstates + 5);
        assertEquals(5, bus.getFrameCycle());

        bus.read(0x8000);
        bus.reset();
        cpu.passCycles(7);
        assertEquals(7, bus.getFrameCycle());
    }

    @Test
    public void testPortContention() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        assertEquals("C:1, C:1, C:1, C:1", 12, portWaitStates(0x40FF));
        assertEquals("C:1, C:3", 6, portWaitStates(0x40FE));
        assertEquals("N:1, C:3", 5, portWaitStates(0x80FE));
        assertEquals("N:4", 0, portWaitStates(0x80FF));
    }

    private int portWaitStates(int port) {
        bus.reset();
        cpu.waitStates = 0;
        cpu.passCycles(FIRST_CONTENDED);
        cpu.ports.get(port & 0xFF).read(port);
        assertEquals(FIRST_CONTENDED + cpu.waitStates + 4, bus.getFrameCycle());
        return cpu.waitStates;
    }

    @Test
    public void testUnusedPortReadsFloatingBus() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        bus.write(0x4000, new Byte[]{0x12, 0x56});
        bus.write(0x5800, new Byte[]{0x34, 0x78});
        int first = 0;
        while (ModelProfile.ZX_SPECTRUM_48K.getFloatingBusAddress(first) < 0) {
            first++;
        }
        List<Integer> values = new ArrayList<>();
        for (int i = -1; i < 5; i++) {
            bus.reset();
            cpu.passCycles(first + i - 3);
            values.add(cpu.ports.get(0xFF).read(0x00FF) & 0xFF);
        }

        assertEquals(List.of(0xFF, 0x12, 0x34, 0x56, 0x78, 0xFF), values);
    }

    @Test
    public void testPortIsSharedByDevices() throws Exception {
        bus = new ZxSpectrumBusImpl(ModelProfile.ZX_SPECTRUM_48K, false);
        PortStub first = new PortStub(0xBF);
        PortStub second = new PortStub(0xE5);
        assertTrue(bus.attachDevice(0xFE, first)); // devices can be initialized before the bus
        assertTrue(bus.attachDevice(0xFE, first));
        initialize();
        assertTrue(bus.attachDevice(0xFE, second));

        DeviceContext<Byte> port = cpu.ports.get(0xFE);
        assertEquals((byte) 0xA5, (byte) port.read(0x7FFE));
        port.write(0x12FE, (byte) 3);
        assertEquals(List.of(0x7FFE, 0x12FE), first.ports);
        assertEquals(List.of(0x7FFE, 0x12FE), second.ports);

        bus.detachDevice(0xFE, second);
        assertEquals((byte) 0xBF, (byte) port.read(0x7FFE));
        bus.detachDevice(0xFE);
        assertEquals((byte) 0xFF, (byte) port.read(0x7FFE));
    }

    @Test
    public void testPortTakenOnCpuIsReportedAndOthersAreDetached() {
        bus = new ZxSpectrumBusImpl(ModelProfile.ZX_SPECTRUM_48K, false);
        PortStub other = new PortStub(0);
        cpu.attachDevice(0x10, other);

        assertThrows(PluginInitializationException.class, this::initialize);
        bus.destroy();
        assertEquals(1, cpu.ports.size());
    }

    @Test
    public void testDestroyDisconnectsBus() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        bus.destroy();

        assertTrue(cpu.ports.isEmpty());
        assertTrue(cpu.cpuListeners.isEmpty());
        assertTrue(cpu.cyclesListeners.isEmpty());
        assertNull(cpu.internalCyclesListener);
    }

    @Test
    public void testRomFilesCannotBeWritten() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K, rom(0x10));
        bus.write(0, (byte) 1);
        assertEquals(0x10, (byte) bus.peek(0));
        assertEquals(0, (byte) memory.peek(0));
    }

    @Test
    public void testRomCanBeInMemory() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        memory.write(0, (byte) 0x10);
        assertEquals(0x10, (byte) bus.peek(0));
    }

    @Test
    public void test16kHasNoUpperRam() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_16K);
        bus.write(0x7FFF, (byte) 1);
        bus.write(0x8000, (byte) 2);
        assertEquals(1, (byte) bus.peek(0x7FFF));
        assertEquals((byte) 0xFF, (byte) bus.peek(0x8000));
    }

    @Test
    public void test128PagesRomRamAndScreenUntilLocked() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_128K, rom(0x10), rom(0x20));
        bus.write(0x4000, (byte) 0x15);
        bus.write(0x8000, (byte) 0x12);
        bus.write(0xC000, (byte) 0x10);
        assertEquals(0x10, (byte) bus.peek(0));

        out(0x7FFD, 0x10 | 5);
        assertArrayEquals(new byte[]{0x20, 0x15, 0x12, 0x15}, windows());

        out(0x3FFD, 0x18 | 7); // only A15 and A1 are decoded
        bus.write(0xC000, (byte) 0x17);
        assertEquals(0x15, (byte) bus.peek(0x4000));
        assertEquals(0x17, bus.readScreenMemory(0x4000));

        out(0x7FFD, 0x20 | 2);
        out(0x7FFD, 7);
        assertArrayEquals(new byte[]{0x10, 0x15, 0x12, 0x12}, windows());
        assertEquals(0x15, bus.readScreenMemory(0x4000));

        bus.reset();
        assertEquals(0x10, (byte) bus.peek(0xC000));
        out(0x7FFD, 7);
        assertEquals(0x17, (byte) bus.peek(0xC000));
    }

    @Test
    public void testReadOfPagingPortPagesMemoryOf128() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_128K, rom(0x10), rom(0x20));
        cpu.ports.get(0xFD).read(0x7FFD); // the idle bus is FFh
        assertEquals(0x20, (byte) bus.peek(0));
        out(0x7FFD, 0);
        assertEquals("Paging is locked", 0x20, (byte) bus.peek(0));

        create(ModelProfile.ZX_SPECTRUM_PLUS_3, rom(0x10), rom(0x11), rom(0x12), rom(0x13));
        cpu.ports.get(0xFD).read(0x7FFD);
        assertEquals(0x10, (byte) bus.peek(0));
    }

    @Test
    public void test128ContendsOddBanks() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_128K, rom(0), rom(0));
        cpu.passCycles(ModelProfile.ZX_SPECTRUM_128K.firstContendedTstate);
        bus.read(0xC000);
        bus.read(0x8000);
        assertEquals(0, cpu.waitStates);

        bus.reset();
        out(0x7FFD, 3);
        cpu.passCycles(ModelProfile.ZX_SPECTRUM_128K.firstContendedTstate); // with the cycles of out
        bus.read(0xC000);
        assertEquals(6, cpu.waitStates);
    }

    @Test
    public void testAmstradPagesRomsAndMapsRamToRomWindow() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_PLUS_3, rom(0x10), rom(0x11), rom(0x12), rom(0x13));
        out(0x7FFD, 0x10);
        assertEquals(0x11, (byte) bus.peek(0));
        out(0x1FFD, 4);
        assertEquals(0x13, (byte) bus.peek(0));
        out(0x7FFD, 4);
        assertEquals(0x12, (byte) bus.peek(0));

        bus.write(0xC000, (byte) 0x44);
        out(0x1FFD, 3); // banks 4, 5, 6, 7
        assertEquals(0x44, (byte) bus.peek(0));
        bus.write(0, (byte) 0x45);
        out(0x1FFD, 0);
        assertEquals(0x10, (byte) bus.peek(0));
        assertEquals(0x45, (byte) bus.peek(0xC000));
        assertEquals((byte) 0xFE, (byte) cpu.ports.get(0xFD).read(0x0FFD));
    }

    @Test
    public void testTimexExtensionHidesMemory() throws Exception {
        create(ModelProfile.TIMEX_TC2048, rom(0x10));
        bus.write(0x4000, (byte) 0x15);
        bus.write(0x6000, (byte) 0x16);
        out(0xF4, 0x05);
        bus.write(0x4000, (byte) 1);

        assertEquals((byte) 0xFF, (byte) bus.peek(0));
        assertEquals((byte) 0xFF, (byte) bus.peek(0x4000));
        assertEquals(0x16, (byte) bus.peek(0x6000));
        assertEquals(0x15, bus.readScreenMemory(0x4000));
        assertEquals(5, (byte) cpu.ports.get(0xF4).read(0xF4));

        out(0xF4, 0);
        assertEquals(0x15, (byte) bus.peek(0x4000));
    }

    @Test
    public void testGamaPagesUpperRamAndReadsJoysticks() throws Exception {
        create(ModelProfile.DIDAKTIK_GAMA_89, rom(0));
        out(0x7F, 0x92); // A and B are inputs, C is output
        bus.write(0x8000, (byte) 0x12);
        bus.write(0xC000, (byte) 0x10);
        out(0x7F, 1); // set bit 0 of C
        bus.write(0x8000, (byte) 0x16);
        bus.write(0xC000, (byte) 0x14);
        out(0x7F, 0);
        assertArrayEquals(new byte[]{0, 0, 0x12, 0x10}, windows());
        out(0x5F, 1);
        assertArrayEquals(new byte[]{0, 0, 0x16, 0x14}, windows());

        bus.setJoystickInput(1, 0x11);
        assertEquals(0x11, (byte) cpu.ports.get(0x1F).read(0x1F));
        assertEquals((byte) 0xFF, (byte) cpu.ports.get(0x3F).read(0x3F));
        bus.setJoystickInput(1, -1);
        assertEquals((byte) 0xFF, (byte) cpu.ports.get(0x1F).read(0x1F));

        out(0x7F, 0x9B); // all ports are inputs
        assertArrayEquals(new byte[]{0, 0, 0x12, 0x10}, windows());
    }

    @Test
    public void testKempstonJoystickOfPentagon() throws Exception {
        create(ModelProfile.PENTAGON_128K, rom(0), rom(0));
        bus.setJoystickInput(1, 0x11);
        assertEquals(0x11, (byte) cpu.ports.get(0x1F).read(0x1F));
        bus.setJoystickInput(1, -1);
        assertEquals(0, (byte) cpu.ports.get(0x1F).read(0x1F));
    }

    @Test
    public void testMemoryListenersSeeEveryChange() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        List<String> changes = new ArrayList<>();
        bus.addMemoryListener((from, to) -> changes.add(from + "-" + to));
        bus.write(0x4000, (byte) 1);
        memory.write(0x5000, new Byte[]{1, 2});
        assertEquals(List.of("16384-16384", "20480-20481"), changes);

        create(ModelProfile.ZX_SPECTRUM_128K, rom(0), rom(0));
        changes.clear();
        bus.addMemoryListener((from, to) -> changes.add(from + "-" + to));
        bus.write(0xC000, (byte) 1);
        out(0x7FFD, 1);
        out(0x7FFD, 1);
        assertEquals(List.of("49152-49152", "0-65535"), changes);
    }

    @Test
    public void testWrongRomsOrMemoryAreReported() {
        assertThrows(PluginInitializationException.class, () -> create(ModelProfile.ZX_SPECTRUM_128K));
        assertThrows(PluginInitializationException.class,
                () -> create(ModelProfile.ZX_SPECTRUM_48K, rom(0), rom(0)));
        assertThrows(PluginInitializationException.class, () -> new SpectrumMemory(
                ModelProfile.ZX_SPECTRUM_128K, new MemoryContextImpl(1, 0x10000), List.of(rom(0), rom(0))));
        assertThrows(PluginInitializationException.class, () -> new ZxSpectrumBusImpl(ModelProfile.ZX_SPECTRUM_48K, false)
                .initialize(new CpuStub(false), new MemoryContextImpl(1, 0x10000), List.of()));
    }

    @Test
    public void testTapeLine() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        assertFalse(bus.isTapeEarDriven());
        bus.getTapeEar().write(0, (byte) 1);
        assertTrue(bus.isTapeEarHigh());
        bus.getTapeEar().write(0, (byte) 0);
        assertFalse(bus.isTapeEarHigh());
        assertTrue(bus.isTapeEarDriven());
        bus.releaseTapeEarLine();
        assertFalse(bus.isTapeEarDriven());
    }

    @Test
    public void testPortDeviceSeesOnlyItsPorts() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        List<Integer> written = new ArrayList<>();
        bus.attachDevice(0xFD, new PortDevice() {
            @Override
            public boolean canRead(int port) {
                return port == 0xFFFD;
            }

            @Override
            public boolean canWrite(int port) {
                return port == 0xBFFD;
            }

            @Override
            public Byte read(int port) {
                return 5;
            }

            @Override
            public void write(int port, Byte value) {
                written.add(port);
            }
        });
        out(0xFFFD, 1);
        out(0xBFFD, 1);
        assertEquals(List.of(0xBFFD), written);
        assertEquals(5, cpu.ports.get(0xFD).read(0xFFFD).byteValue());

        bus.write(0x5800, (byte) 0x38);
        bus.write(0x4000, (byte) 0x38);
        bus.reset();
        boolean floating = false;
        for (int i = 0; i < ModelProfile.ZX_SPECTRUM_48K.frameTstates; i += 4) {
            floating |= cpu.ports.get(0xFD).read(0xBFFD) == 0x38;
            cpu.passCycles(4);
        }
        assertTrue("The floating bus is visible", floating);
    }

    @Test
    public void testRomOverlaySwitchesAtOpcodeFetch() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K, rom(1));
        List<Integer> changes = new ArrayList<>();
        RomOverlayStub overlay = new RomOverlayStub();
        bus.setRomOverlay(overlay);
        bus.addMemoryListener((from, to) -> changes.add(to));

        bus.write(0x8000, new Byte[]{0x3A, 0, 0x3D}); // ld a,(3D00h)
        changes.clear();
        bus.read(0x8000);
        bus.read(0x8001);
        bus.read(0x8002);
        bus.read(0x3D00);
        cpu.passCycles(13);
        assertFalse("Reading data does not turn it on", overlay.active);

        assertEquals(77, bus.read(0x3D00).byteValue());
        cpu.passCycles(4);
        assertEquals(77, bus.peek(0).byteValue());
        assertEquals(List.of(0x3FFF), changes);

        bus.read(0x8000);
        cpu.passCycles(4);
        assertEquals(1, bus.peek(0).byteValue());
        assertEquals(List.of(0x3FFF, 0x3FFF), changes);
    }

    @Test
    public void testRomOverlayProtectsRomInMemory() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_48K);
        RomOverlayStub overlay = new RomOverlayStub();
        bus.setRomOverlay(overlay);
        overlay.active = true;
        bus.write(0, (byte) 5);
        bus.write(0x4000, (byte) 6);
        assertEquals(6, bus.peek(0x4000).byteValue());
        overlay.active = false;
        assertEquals(0, bus.peek(0).byteValue());

        overlay.active = true;
        bus.reset();
        assertFalse(overlay.active);
    }

    @Test
    public void testRomOverlayKnowsIfBasicRomIsSelected() throws Exception {
        create(ModelProfile.ZX_SPECTRUM_PLUS_3, rom(0), rom(1), rom(2), rom(3));
        RomOverlayStub overlay = new RomOverlayStub();
        bus.setRomOverlay(overlay);

        out(0x7FFD, 0x10);
        bus.read(0x3D00);
        assertFalse(overlay.active);

        bus.reset();
        out(0x1FFD, 4);
        out(0x7FFD, 0x30);
        assertTrue(bus.isPagingLocked());
        bus.read(0x3D00);
        assertTrue(overlay.active);
    }

    @Test
    public void testRomOverlayHidesKempstonJoystickOfPentagon() throws Exception {
        create(ModelProfile.PENTAGON_128K, rom(0), rom(1));
        RomOverlayStub overlay = new RomOverlayStub();
        bus.setRomOverlay(overlay);
        bus.setJoystickInput(1, 16);
        assertEquals(16, cpu.ports.get(0x1F).read(0x1F).byteValue());
        bus.attachDevice(0x1F, new PortStub(0x81));
        assertEquals("Both joysticks work", (byte) 0x91, cpu.ports.get(0x1F).read(0x1F).byteValue());

        overlay.active = true;
        assertEquals((byte) 0x81, cpu.ports.get(0x1F).read(0x1F).byteValue());
    }

    private void create(ModelProfile profile, byte[]... roms) throws PluginInitializationException {
        cpu.ports.clear();
        cpu.cyclesListeners.clear();
        bus = new ZxSpectrumBusImpl(profile, false);
        initialize(roms);
    }

    private void initialize(byte[]... roms) throws PluginInitializationException {
        memory = new MemoryContextImpl(2, 0x10000);
        bus.initialize(cpu, memory, List.of(roms));
    }

    private void out(int port, int value) {
        cpu.ports.get(port & 0xFF).write(port, (byte) value);
    }

    private byte[] windows() {
        return new byte[]{bus.peek(0), bus.peek(0x4000), bus.peek(0x8000), bus.peek(0xC000)};
    }

    private static byte[] rom(int firstByte) {
        byte[] rom = new byte[0x4000];
        rom[0] = (byte) firstByte;
        return rom;
    }

    /**
     * ROM full of 77, which is active after the CPU fetches an opcode from 3Dxxh.
     */
    private static final class RomOverlayStub implements RomOverlay {
        private boolean active;

        @Override
        public void opcodeFetch(int address, boolean basicRom) {
            active = address >>> 8 == 0x3D && basicRom;
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public byte read(int address) {
            return 77;
        }

        @Override
        public void reset() {
            active = false;
        }
    }

    private static final class PortStub implements DeviceContext<Byte> {
        private final List<Integer> ports = new ArrayList<>();
        private final byte value;

        private PortStub(int value) {
            this.value = (byte) value;
        }

        @Override
        public Class<Byte> getDataType() {
            return Byte.class;
        }

        @Override
        public boolean canRead() {
            return true;
        }

        @Override
        public boolean canWrite() {
            return true;
        }

        @Override
        public Byte read(int port) {
            ports.add(port);
            return value;
        }

        @Override
        public void write(int port, Byte data) {
            ports.add(port);
        }
    }
}
