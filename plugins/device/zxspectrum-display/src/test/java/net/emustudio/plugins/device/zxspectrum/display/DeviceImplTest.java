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
package net.emustudio.plugins.device.zxspectrum.display;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import org.easymock.Capture;
import org.junit.After;
import org.junit.Test;

import java.util.Optional;
import java.util.function.BooleanSupplier;

import static net.emustudio.plugins.device.zxspectrum.display.FrameClock.FRAME_CYCLES;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    private static final long TIMEOUT_MILLIS = 5000;

    private final CpuStub cpu = new CpuStub(true);
    private final MemoryStub memory = new MemoryStub();
    private PixelScreenStub pixelScreen;
    private Capture<Runnable> windowClosed;
    private DeviceImpl device;

    @After
    public void tearDown() {
        if (device != null) {
            device.destroy();
        }
    }

    private static PluginSettings createSettings(int borderSize) {
        PluginSettings settings = createMock(PluginSettings.class);
        expect(settings.getInt(DeviceImpl.BORDER_SIZE)).andReturn(Optional.of(borderSize)).anyTimes();
        replay(settings);
        return settings;
    }

    private ApplicationApi createApi(RunMode runMode, ContextZ80 cpu, MemoryContext<?> memory) throws Exception {
        ContextPool pool = createMock(ContextPool.class);
        expect(pool.getOrThrow(ContextZ80.class)).andReturn(cpu).anyTimes();
        expect(pool.getOrThrow(MemoryContext.class)).andReturn(memory).anyTimes();
        replay(pool);

        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        expect(api.getRunMode()).andReturn(runMode).anyTimes();
        if (runMode.isGui()) {
            expect(api.getGUI()).andReturn(createGui()).anyTimes();
        }
        replay(api);
        return api;
    }

    private GUI createGui() {
        windowClosed = newCapture();
        Window window = createNiceMock(Window.class);
        expect(window.pixelScreen(256 + 2 * 16, 192 + 2 * 16)).andAnswer(() -> {
            pixelScreen = new PixelScreenStub(256 + 2 * 16, 192 + 2 * 16);
            return pixelScreen;
        }).once();
        expect(window.onKey(anyObject(KeyListener.class))).andReturn(window).anyTimes();
        expect(window.onClose(capture(windowClosed))).andReturn(window).once();
        replay(window);

        GUI gui = createMock(GUI.class);
        expect(gui.window(anyString())).andReturn(window).once();
        replay(gui);
        return gui;
    }

    private DeviceImpl createDevice(RunMode runMode) throws Exception {
        device = new DeviceImpl(0L, createApi(runMode, cpu, memory), createSettings(16));
        device.initialize();
        return device;
    }

    private DeviceContext<Byte> port() {
        return cpu.ports.get(Port.NUMBER);
    }

    private static void waitFor(BooleanSupplier condition) throws InterruptedException {
        long end = System.currentTimeMillis() + TIMEOUT_MILLIS;
        while (!condition.getAsBoolean()) {
            assertTrue("Timeout", System.currentTimeMillis() < end);
            Thread.sleep(5);
        }
    }

    @Test
    public void testDescriptorIsFromTheBuild() throws Exception {
        DeviceImpl newDevice = new DeviceImpl(0L, createApi(RunMode.GUI, cpu, memory), createSettings(16));
        PluginDescriptor descriptor = newDevice.getDescriptor();

        assertFalse(descriptor.getVersion().contains("@"));
        assertTrue(descriptor.getProvides().isEmpty());
        assertEquals(2, descriptor.getRequires().size());
    }

    @Test
    public void testInitializeAttachesPortFE() throws Exception {
        createDevice(RunMode.GUI);

        DeviceContext<Byte> port = port();
        assertEquals(Byte.class, port.getDataType());
        assertTrue(port.canRead());
        assertTrue(port.canWrite());
        assertEquals(1, cpu.cyclesListeners.size());
        assertEquals(1, cpu.cpuListeners.size());
        assertEquals(1, memory.getMemoryListenersCount());
    }

    @Test(expected = PluginInitializationException.class)
    public void testTakenPortFails() throws Exception {
        cpu.attachDevice(Port.NUMBER, new Port(new Keyboard(), new Screen(memory, 0)));
        createDevice(RunMode.GUI);
    }

    @Test(expected = PluginInitializationException.class)
    public void testTooLargeBorderFails() throws Exception {
        device = new DeviceImpl(0L, createApi(RunMode.GUI, cpu, memory), createSettings(DeviceImpl.MAX_BORDER_SIZE + 1));
        device.initialize();
    }

    @Test(expected = PluginInitializationException.class)
    @SuppressWarnings("unchecked")
    public void testMemoryWithOtherCellsFails() throws Exception {
        MemoryContext<Short> shortMemory = createNiceMock(MemoryContext.class);
        expect(shortMemory.getCellType()).andReturn(Short.class).anyTimes();
        replay(shortMemory);

        device = new DeviceImpl(0L, createApi(RunMode.GUI, cpu, shortMemory), createSettings(16));
        device.initialize();
    }

    @Test
    public void testEachFrameInterruptsCpuAndAdvancesFlash() throws Exception {
        createDevice(RunMode.GUI);

        cpu.passCycles(FRAME_CYCLES - 1);
        assertEquals(0, cpu.interrupts.get());
        cpu.passCycles(13);
        assertEquals(1, cpu.interrupts.get());

        cpu.passCycles(Screen.FLASH_FRAMES * FRAME_CYCLES);
        assertEquals(Screen.FLASH_FRAMES + 1, cpu.interrupts.get());
        assertTrue(device.getScreen().isFlashInverted());
    }

    @Test
    public void testResetStartsNewFrameWithWhiteBorder() throws Exception {
        createDevice(RunMode.GUI);
        port().write(0x02FE, (byte) 2);
        cpu.passCycles(FRAME_CYCLES - 1);

        device.reset();
        cpu.passCycles(1);

        assertEquals(0, cpu.interrupts.get());
        assertEquals(Screen.RESET_BORDER, device.getScreen().getBorder());
    }

    @Test
    public void testCliModeHasNoWindowButDeviceWorks() throws Exception {
        createDevice(RunMode.CLI_AUTO);

        assertFalse(device.isGuiSupported());
        assertTrue(device.isAutomationSupported());
        device.showGUI();

        port().write(0x00FE, (byte) 1);
        assertEquals(1, device.getScreen().getBorder());
        assertEquals((byte) 0xFF, (byte) port().read(0x00FE));
        cpu.passCycles(FRAME_CYCLES);
        assertEquals(1, cpu.interrupts.get());
    }

    @Test
    public void testFramesFollowRealTimeWhenCpuDoesNotCountCycles() throws Exception {
        CpuStub timeless = new CpuStub(false);
        device = new DeviceImpl(0L, createApi(RunMode.CLI_AUTO, timeless, memory), createSettings(16));
        device.initialize();
        assertTrue(timeless.cyclesListeners.isEmpty());

        Thread.sleep(5 * DeviceImpl.FRAME_MILLIS);
        assertEquals(0, timeless.interrupts.get());

        timeless.runState = CPU.RunState.STATE_RUNNING;
        waitFor(() -> timeless.interrupts.get() >= 3);

        device.destroy();
        int interrupts = timeless.interrupts.get();
        Thread.sleep(5 * DeviceImpl.FRAME_MILLIS);
        assertEquals(interrupts, timeless.interrupts.get());
    }

    @Test
    public void testDestroyDetachesPortAndListeners() throws Exception {
        createDevice(RunMode.GUI);

        device.destroy();

        assertNull(port());
        assertTrue(cpu.cyclesListeners.isEmpty());
        assertTrue(cpu.cpuListeners.isEmpty());
        assertEquals(0, memory.getMemoryListenersCount());
    }

    @Test
    public void testDestroyWithoutInitializeDoesNothing() throws Exception {
        device = new DeviceImpl(0L, createApi(RunMode.GUI, cpu, memory), createSettings(16));
        device.destroy();
    }

    @Test
    public void testWindowShowsPictureAndPassesKeys() throws Exception {
        memory.write(Screen.ATTRIBUTES_START, 0b00_010_000);
        createDevice(RunMode.GUI);
        assertTrue(device.isGuiSupported());

        device.showGUI();

        assertTrue(pixelScreen.focused);
        assertTrue(pixelScreen.draws.get() > 0);
        assertEquals(Screen.colour(Screen.RESET_BORDER, false), pixelScreen.pixel(0, 0));
        assertEquals(Screen.colour(2, false), pixelScreen.pixel(16, 16));

        pixelScreen.keyListener.keyChanged(new KeyEvent(Key.of(Key.Code.A), 'a', true));
        pixelScreen.keyListener.keyChanged(new KeyEvent(Key.of(Key.Code.S), 's', true));
        assertEquals((byte) 0xFC, (byte) port().read(0xFDFE));

        pixelScreen.keyListener.focusLost();
        assertEquals((byte) 0xFF, (byte) port().read(0xFDFE));
        windowClosed.getValue().run();
        assertFalse(device.getScreen().isAttached());

        device.showGUI();
        assertTrue(device.getScreen().isAttached());
    }

    @Test
    public void testFrameRedrawsWindow() throws Exception {
        createDevice(RunMode.GUI);
        device.showGUI();
        int draws = pixelScreen.draws.get();

        port().write(0x00FE, (byte) 4);
        cpu.passCycles(FRAME_CYCLES);

        waitFor(() -> pixelScreen.draws.get() > draws);
        waitFor(() -> pixelScreen.pixel(0, 0) == Screen.colour(4, false));
    }

    @Test
    public void testChangeOfScreenMemoryRedrawsStoppedComputer() throws Exception {
        createDevice(RunMode.GUI);
        device.showGUI();

        memory.write(Screen.ATTRIBUTES_START, 0b00_001_000);

        waitFor(() -> pixelScreen.pixel(16, 16) == Screen.colour(1, false));
    }
}
