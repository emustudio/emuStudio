/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.i8086.api.Context8086;
import net.emustudio.plugins.device.i8087.api.Coprocessor8087;
import net.emustudio.plugins.device.ibmxt.api.XtCheckContext;
import net.emustudio.plugins.device.pcdisk.api.PcDiskContext;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import net.emustudio.plugins.device.pcpit.api.PitContext;
import net.emustudio.plugins.device.pcspeaker.api.SpeakerContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import org.easymock.Capture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.event.FocusListener;
import java.awt.event.KeyListener;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    private static final long PLUGIN_ID = 17;
    private static final int CLOCK_KHZ = 10;

    @Rule
    public final TemporaryFolder files = new TemporaryFolder();

    private final ApplicationApi api = mock(ApplicationApi.class);
    private final ContextPool pool = mock(ContextPool.class);
    private final PluginSettings settings = mock(PluginSettings.class);
    @SuppressWarnings("unchecked")
    private final MemoryContext<Byte> backing = mock(MemoryContext.class);
    private final Context8086 cpu = mock(Context8086.class);
    private final PcDiskContext disk = mock(PcDiskContext.class);
    private final VideoContext video = mock(VideoContext.class);
    private final PicContext pic = mock(PicContext.class);
    private final PitContext pit = mock(PitContext.class);
    private final DmaContext dma = mock(DmaContext.class);
    private final FloppyContext floppy = mock(FloppyContext.class);
    private final SpeakerContext speaker = mock(SpeakerContext.class);
    private final Object[] collaborators = {api, pool, settings, backing, cpu, disk, video, pic, pit, dma, floppy, speaker};
    private final Capture<Context> registered = newCapture();
    private final Capture<Context> checks = newCapture();
    private final Capture<Context8086.Bus> attached = newCapture();
    private final Capture<Context8086.Bus> detached = newCapture();
    private String biosSetting;
    private String keyboardSetting;
    private Integer keyboardDelay;
    private Integer ramKiB;

    @Test
    public void initializesHeadlessMemoryAndDiskMappingsAndDetachesTheSameBus() throws Exception {
        Path bios = createBios("system.rom", 8192, 0x31);
        biosSetting = "  " + bios + "  ";
        expectHardware(new byte[]{0x55, (byte) 0xaa});
        expect(backing.read(0x00123)).andReturn((byte) 0x13);
        expect(backing.read(0xb8000)).andReturn((byte) 0x24);
        expect(disk.readData(0x320)).andReturn(0x91);
        cpu.attachBus(capture(attached));
        cpu.detachBus(capture(detached));
        DeviceImpl device = start(null);

        device.initialize();

        assertTrue(device.isAutomationSupported());
        assertFalse(device.isGuiSupported());
        assertFalse(device.isShowSettingsSupported());
        device.showGUI(null);
        device.showSettings(null);
        assertEquals(0x13, read(0x00123));
        assertEquals(0x24, read(0xb8000));
        assertEquals(0x31, read(0xfe000));
        assertEquals(0xf4, read(0xffff0));
        assertEquals(0x55, read(0xc8000));
        assertEquals(0xaa, read(0xc8001));
        assertEquals(0x91, attached.getValue().readPort(0x320));

        device.destroy();
        assertSame(attached.getValue(), detached.getValue());
        verify(collaborators);
    }

    @Test
    public void keepsGuiUsableWithAnIdleResetVectorWhenBiosIsMissing() throws Exception {
        biosSetting = missingFile("missing.rom").toString();
        expectHardware(new byte[0]);
        Capture<KeyListener> keyboard = newCapture();
        Capture<FocusListener> focus = newCapture();
        video.setKeyboard(capture(keyboard), capture(focus));
        video.setKeyboard(null, null);
        cpu.attachBus(capture(attached));
        cpu.detachBus(capture(detached));
        DeviceImpl device = start(mock(GUI.class));

        device.initialize();

        assertTrue(device.isGuiSupported());
        assertTrue(device.isShowSettingsSupported());
        assertSame(keyboard.getValue(), focus.getValue());
        assertEquals(0, read(0xfffef));
        assertEquals(0xf4, read(0xffff0));
        assertEquals(0, read(0xffff1));
        assertEquals(0xff, read(0xc8000));
        assertEquals(0xff, attached.getValue().readPort(0x320));

        biosSetting = createBios("installed.rom", 8192, 0x41).toString();
        device.reset();
        assertEquals(0x41, read(0xfe000));

        device.destroy();
        assertSame(attached.getValue(), detached.getValue());
        verify(collaborators);
    }

    @Test
    public void changesConventionalRamLimitAndSwitchesOnReset() throws Exception {
        biosSetting = createBios("system.rom", 8192, 0x31).toString();
        ramKiB = 128;
        expectHardware(new byte[0]);
        expect(backing.read(0x1ffff)).andReturn((byte) 0x35);
        expect(backing.read(0x20000)).andReturn((byte) 0x42);
        expect(backing.read(0xb8000)).andReturn((byte) 0x24);
        expect(pit.output(2)).andReturn(false).times(2);
        cpu.attachBus(capture(attached));
        DeviceImpl device = start(null);
        device.initialize();

        assertEquals(0x35, read(0x1ffff));
        assertEquals(0xff, read(0x20000));
        assertEquals(0x24, read(0xb8000));
        assertEquals(0x05, attached.getValue().readPort(0x62));

        ramKiB = 576;
        device.reset();

        assertEquals(0x42, read(0x20000));
        assertEquals(0x09, attached.getValue().readPort(0x62));
        verify(collaborators);
    }

    @Test
    public void rejectsUnsupportedConventionalRamBeforeAttachingBus() throws Exception {
        biosSetting = createBios("system.rom", 8192, 0x31).toString();
        ramKiB = 127;
        expectMemoryAndCpu();
        DeviceImpl device = start(null);

        PluginInitializationException failure = assertThrows(PluginInitializationException.class, device::initialize);

        assertTrue(failure.getMessage().contains("conventionalRamKiB"));
        verify(collaborators);
    }

    @Test
    public void routesCheckInputsToCpuNmiAndPreservesLatchesDuringDebuggerReads() throws Exception {
        biosSetting = createBios("system.rom", 8192, 0x31).toString();
        expectHardware(new byte[]{0x55});
        expect(backing.read(0xb8000)).andReturn((byte) 0x24);
        expect(pit.output(2)).andStubReturn(false);
        pit.gate(2, false);
        expectLastCall().times(3);
        cpu.attachBus(capture(attached));
        cpu.signalNonMaskableInterrupt();
        expectLastCall().times(2);
        DeviceImpl device = start(null);
        device.initialize();
        Context8086.Bus bus = attached.getValue();
        XtCheckContext inputs = (XtCheckContext) checks.getValue();

        inputs.signalRamParityError();
        assertEquals(0x8d, bus.readPort(0x62));
        bus.writePort(0xa0, 0x80);
        inputs.signalIoChannelCheck();
        assertEquals(0xcd, bus.readPort(0x62));

        // Inspect the same mapped memory context used by the CPU debugger.
        assertEquals(0xf4, read(0xffff0));
        assertEquals(0x55, read(0xc8000));
        assertEquals(0x24, read(0xb8000));
        assertEquals(0xcd, bus.readPort(0x62));

        bus.writePort(0x61, 0x30);
        inputs.signalRamParityError();
        inputs.signalIoChannelCheck();
        assertEquals(0x0d, bus.readPort(0x62));
        bus.writePort(0x61, 0x10);
        inputs.signalIoChannelCheck();
        assertEquals(0x4d, bus.readPort(0x62));

        device.reset();
        assertEquals(0x0d, bus.readPort(0x62));
        bus.writePort(0x61, 0);
        inputs.signalIoChannelCheck();
        assertEquals(0x4d, bus.readPort(0x62));
        verify(collaborators);
    }

    @Test
    public void rejectsBackingMemorySmallerThanOneMebibyte() throws Exception {
        expect(pool.getMemory(PLUGIN_ID, Byte.class)).andReturn(backing);
        expect(backing.getSize()).andReturn(0xfffff);
        DeviceImpl device = start(null);

        PluginInitializationException failure = assertThrows(PluginInitializationException.class, device::initialize);

        assertTrue(failure.getMessage().contains("requires a 1 MiB memory backing"));
        assertTrue(failure.getCause() instanceof IOException);
        verify(collaborators);
    }

    @Test
    public void reportsMissingBiosInHeadlessModeWithoutAttachingBus() throws Exception {
        Path missing = missingFile("missing.rom");
        biosSetting = missing.toString();
        expectMemoryAndCpu();
        DeviceImpl device = start(null);

        PluginInitializationException failure = assertThrows(PluginInitializationException.class, device::initialize);

        assertTrue(failure.getMessage().startsWith("IBM PC/XT: "));
        assertEquals(missing.toString(), ((NoSuchFileException) failure.getCause()).getFile());
        verify(collaborators);
    }

    @Test
    public void reportsBlankBiosSettingAsAConfigurationError() throws Exception {
        biosSetting = "   ";
        expectMemoryAndCpu();
        DeviceImpl device = start(mock(GUI.class));

        PluginInitializationException failure = assertThrows(PluginInitializationException.class, device::initialize);

        assertTrue(failure.getMessage().contains("Set firmwareFileName"));
        verify(collaborators);
    }

    @Test
    public void reportsMissingKeyboardScriptAndRemovesGuiListenersOnFailure() throws Exception {
        biosSetting = createBios("system.rom", 8192, 0x31).toString();
        Path missing = missingFile("missing.raw");
        keyboardSetting = missing.toString();
        expectHardware(new byte[0]);
        video.setKeyboard(isA(XtKeyboardInput.class), isA(XtKeyboardInput.class));
        video.setKeyboard(null, null);
        cpu.detachBus(isA(Context8086.Bus.class));
        expectLastCall().anyTimes();
        DeviceImpl device = start(mock(GUI.class));

        PluginInitializationException failure = assertThrows(PluginInitializationException.class, device::initialize);

        assertEquals(missing.toString(), ((NoSuchFileException) failure.getCause()).getFile());
        verify(collaborators);
    }

    @Test
    public void rejectsNegativeKeyboardDelayWithoutAttachingBus() throws Exception {
        biosSetting = createBios("system.rom", 8192, 0x31).toString();
        keyboardDelay = -1;
        expectHardware(new byte[0]);
        cpu.detachBus(isA(Context8086.Bus.class));
        expectLastCall().anyTimes();
        DeviceImpl device = start(null);

        PluginInitializationException failure = assertThrows(PluginInitializationException.class, device::initialize);

        assertTrue(failure.getMessage().contains("keyboardDelayMillis must be nonnegative"));
        verify(collaborators);
    }

    @Test
    public void resetReplacesBiosOnlyAfterLoadingAValidSelection() throws Exception {
        biosSetting = createBios("original.rom", 8192, 0x31).toString();
        expectHardware(new byte[0]);
        cpu.attachBus(capture(attached));
        DeviceImpl device = start(null);
        device.initialize();
        assertEquals(0x31, read(0xfe000));
        assertEquals(0xff, read(0xfc000));

        biosSetting = missingFile("missing.rom").toString();
        device.reset();
        assertEquals(0x31, read(0xfe000));

        biosSetting = "   ";
        device.reset();
        assertEquals(0x31, read(0xfe000));

        biosSetting = files.newFile("invalid.rom").getPath();
        IllegalStateException failure = assertThrows(IllegalStateException.class, device::reset);
        assertTrue(failure.getMessage().contains("must be an 8, 16, 32, 40 or 64 KiB system ROM"));
        assertEquals(0x31, read(0xfe000));

        biosSetting = createBios("replacement.rom", 16384, 0x62).toString();
        device.reset();
        assertEquals(0xff, read(0xfbfff));
        assertEquals(0x62, read(0xfc000));
        assertEquals(0, read(0xfe000));
        verify(collaborators);
    }

    @Test
    public void convertsKeyboardDelayToCpuCyclesAndReloadsTheScriptOnReset() throws Exception {
        biosSetting = createBios("system.rom", 8192, 0x31).toString();
        Path script = files.newFile("keys.raw").toPath();
        Files.write(script, new byte[]{(byte) 0x9e});
        keyboardSetting = "  " + script + "  ";
        keyboardDelay = 3;
        expectHardware(new byte[0]);
        cpu.attachBus(capture(attached));
        pit.gate(2, false);
        expectLastCall().times(2);
        dma.releaseBus();
        expectLastCall().times(4);
        for (int channel = 0; channel < 3; channel++) {
            expect(pit.advance(channel, 7)).andReturn(0).times(2);
        }
        dma.refresh(0);
        expectLastCall().times(2);
        expect(pit.output(2)).andReturn(false).times(4);
        video.advance(29);
        expectLastCall().times(2);
        video.advance(1);
        expectLastCall().times(2);
        speaker.advance(29, false, false);
        expectLastCall().times(2);
        speaker.advance(1, false, false);
        expectLastCall().times(2);
        pic.raise(1);
        expectLastCall().times(2);
        DeviceImpl device = start(null);
        device.initialize();
        Context8086.Bus bus = attached.getValue();

        assertScriptStartsAtThirtyCycles(bus, 0x9e);
        Files.write(script, new byte[]{0x30});
        device.reset();
        assertScriptStartsAtThirtyCycles(bus, 0x30);
        verify(collaborators);
    }

    @Test
    public void firmwareAcceptsEachSupportedSizeAndPreservesImageBytes() throws Exception {
        Path image = files.newFile("bios.rom").toPath();
        for (int size : new int[]{8192, 16384, 32768, 40960, 65536}) {
            byte[] expected = new byte[size];
            expected[0] = 0x55;
            expected[size / 2] = 0x12;
            expected[size - 1] = (byte) 0xaa;
            Files.write(image, expected);

            assertArrayEquals(size + "-byte BIOS", expected, DeviceImpl.firmware(image));
        }
    }

    @Test
    public void firmwareRejectsUnspecifiedAndUnsupportedImages() throws Exception {
        Path image = files.newFile("bios.rom").toPath();
        assertThrows(IOException.class, () -> DeviceImpl.firmware(null));
        for (int size : new int[]{0, 8191, 8193, 24576, 65537}) {
            Files.write(image, new byte[size]);

            IOException failure = assertThrows(IOException.class, () -> DeviceImpl.firmware(image));

            assertTrue(size + "-byte BIOS", failure.getMessage().contains("system ROM"));
        }
    }

    private DeviceImpl start(GUI gui) {
        expect(api.getContextPool()).andStubReturn(pool);
        expect(api.getGUI()).andStubReturn(gui);
        pool.register(eq(PLUGIN_ID), capture(registered), eq(MemoryContext.class));
        pool.register(eq(PLUGIN_ID), capture(checks), eq(XtCheckContext.class));
        expect(settings.getString("firmwareFileName")).andStubAnswer(() -> Optional.ofNullable(biosSetting));
        expect(settings.getString("keyboardFileName")).andStubAnswer(() -> Optional.ofNullable(keyboardSetting));
        expect(settings.getInt("keyboardDelayMillis")).andStubAnswer(() -> Optional.ofNullable(keyboardDelay));
        expect(settings.getInt(DeviceImpl.CONVENTIONAL_RAM_KIB)).andStubAnswer(() -> Optional.ofNullable(ramKiB));
        replay(collaborators);
        return new DeviceImpl(PLUGIN_ID, api, settings);
    }

    private void expectMemoryAndCpu() throws Exception {
        expect(pool.getMemory(PLUGIN_ID, Byte.class)).andReturn(backing);
        expect(backing.getSize()).andReturn(0x100000);
        expect(pool.get(PLUGIN_ID, Context8086.class)).andReturn(cpu);
        expect(cpu.getCPUFrequency()).andStubReturn(CLOCK_KHZ);
    }

    private void expectHardware(byte[] optionRom) throws Exception {
        expectMemoryAndCpu();
        expect(pool.get(PLUGIN_ID, PcDiskContext.class)).andReturn(disk);
        expect(pool.get(PLUGIN_ID, VideoContext.class)).andReturn(video);
        expect(pool.get(PLUGIN_ID, PicContext.class)).andReturn(pic);
        expect(pool.get(PLUGIN_ID, PitContext.class)).andReturn(pit);
        expect(pool.get(PLUGIN_ID, DmaContext.class)).andReturn(dma);
        expect(pool.get(PLUGIN_ID, FloppyContext.class)).andReturn(floppy);
        expect(pool.get(PLUGIN_ID, SpeakerContext.class)).andReturn(speaker);
        expect(pool.get(PLUGIN_ID, Coprocessor8087.class)).andThrow(new ContextNotFoundException("No 8087 installed"));
        expect(disk.optionRom()).andReturn(optionRom);
        expect(video.memoryAddress()).andReturn(0xb8000);
        expect(video.memorySize()).andReturn(0x4000);
        expect(video.isMonochrome()).andReturn(false);
        expect(video.accepts(anyInt())).andStubReturn(false);
        video.setClockKhz(CLOCK_KHZ);
        speaker.setClockKhz(CLOCK_KHZ);
    }

    private Path createBios(String name, int size, int firstByte) throws IOException {
        byte[] image = new byte[size];
        image[0] = (byte) firstByte;
        image[size - 16] = (byte) 0xf4;
        return Files.write(files.newFile(name).toPath(), image);
    }

    private Path missingFile(String name) {
        return files.getRoot().toPath().resolve(name);
    }

    private int read(int address) {
        return Byte.toUnsignedInt((Byte) ((MemoryContext<?>) registered.getValue()).read(address));
    }

    private void assertScriptStartsAtThirtyCycles(Context8086.Bus bus, int scanCode) {
        bus.writePort(0x61, 0x40);
        bus.advance(29);
        assertEquals(0, bus.readPort(0x60));
        bus.advance(1);
        assertEquals(scanCode, bus.readPort(0x60));
    }
}
