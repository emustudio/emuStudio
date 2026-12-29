/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.plugins.cpu.intel8086.api.Context8086;
import net.emustudio.plugins.device.i8087.api.Coprocessor8087;
import net.emustudio.plugins.device.ibmxt.api.XtExpansionContext;
import net.emustudio.plugins.device.pcdisk.api.PcDiskContext;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import net.emustudio.plugins.device.pcpit.api.PitContext;
import net.emustudio.plugins.device.pcspeaker.api.SpeakerContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;
import org.easymock.Capture;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    private static final int CLOCK_KHZ = 10;

    @Rule
    public final TemporaryFolder files = new TemporaryFolder();

    private final Map<String, Object> settings = new HashMap<>();
    private final ContextPool pool = createNiceMock(ContextPool.class);
    @SuppressWarnings("unchecked")
    private final MemoryContext<Byte> backing = createNiceMock(MemoryContext.class);
    private final Context8086 cpu = createNiceMock(Context8086.class);
    private final PcDiskContext disk = createNiceMock(PcDiskContext.class);
    private final VideoContext video = createNiceMock(VideoContext.class);
    private final PicContext pic = createNiceMock(PicContext.class);
    private Coprocessor8087 coprocessor; // null if the computer does not have it
    private final Capture<MemoryContext> memory = newCapture();
    private final Capture<Context8086.Bus> bus = newCapture();
    private final Dialogs dialogs = createMock(Dialogs.class);
    private RunMode runMode = RunMode.CLI_AUTO;
    private double frequency = CLOCK_KHZ;
    private byte[] optionRom = new byte[0];

    @Before
    public void createSettings() throws IOException {
        settings.put("firmware", createBios(8192, 0x31));
    }

    @Test
    public void mapsMemoryAndPortsUntilDestroyed() throws Exception {
        optionRom = new byte[]{0x55, (byte) 0xaa};
        expect(backing.read(0x123)).andReturn((byte) 0x13);
        expect(backing.read(0xb8000)).andReturn((byte) 0x24);
        expect(disk.read(0x320)).andReturn(0x91);
        DeviceImpl device = createDevice();
        assertEquals(0xff, read(0xffff0));
        assertEquals(0xff, bus.getValue().readPort(0x320));

        device.initialize();

        assertEquals(0x13, read(0x123));
        assertEquals(0x24, read(0xb8000));
        assertEquals(0x31, read(0xfe000));
        assertEquals(0x55, read(0xc8000));
        assertEquals(0x91, bus.getValue().readPort(0x320));

        device.destroy();
        assertEquals(0xff, bus.getValue().readPort(0x320));
    }

    @Test
    public void ramSizeLimitsMemoryAndSetsSwitches() throws Exception {
        settings.put("ram_kb", 128);
        expect(backing.read(0x1ffff)).andReturn((byte) 0x35);
        createDevice().initialize();

        assertEquals(0x35, read(0x1ffff));
        assertEquals(0xff, read(0x20000));
        assertEquals(0x05, bus.getValue().readPort(0x62) & 0x0f);
    }

    @Test
    public void ramOutsideWholeBanksIsNotOnTheMotherboard() throws Exception {
        settings.put("ram_kb", 144);
        expect(backing.read(0x23fff)).andReturn((byte) 0x35);
        createDevice().initialize();

        assertEquals(0x35, read(0x23fff));
        assertEquals(0xff, read(0x24000));
        assertEquals(0x05, bus.getValue().readPort(0x62) & 0x0f);
    }

    @Test
    public void installedCoprocessorSetsItsSwitch() throws Exception {
        coprocessor = replayed(Coprocessor8087.class);
        createDevice().initialize();

        assertEquals(2, bus.getValue().readPort(0x62) & 2);
    }

    @Test
    public void rejectsInvalidSettings() throws Exception {
        assertFails("ram_kb", 48, "ram_kb");
        assertFails("ram_kb", 136, "ram_kb");
        assertFails("ram_kb", 704, "ram_kb");
        assertFails("input_delay_ms", -1, "input_delay_ms");
        assertFails("input_file", files.getRoot().toPath().resolve("missing.txt"), "missing.txt");
        assertFails("firmware", files.getRoot().toPath().resolve("missing.rom"), "missing.rom");
    }

    @Test
    public void startsWithoutUnreadableFiles() throws Exception {
        runMode = RunMode.GUI;
        settings.put("firmware", files.getRoot().toPath().resolve("missing.rom"));
        settings.put("input_file", files.getRoot().toPath().resolve("missing.txt"));
        dialogs.showError(contains("missing.rom"), anyString());
        dialogs.showError(contains("missing.txt"), anyString());
        replay(dialogs);
        DeviceImpl device = createDevice();

        device.initialize();
        device.reset();

        assertEquals(0xff, read(0xffff0));
        verify(dialogs);
    }

    @Test
    public void changedSettingsAreUsedAfterReset() throws Exception {
        runMode = RunMode.GUI;
        expect(backing.read(0x1ffff)).andStubReturn((byte) 0x35);
        DeviceImpl device = createDevice();
        device.initialize();

        settings.put("ram_kb", 64);
        settings.put("firmware", createBios(8192, 0x77));
        settings.put("input_file", Files.writeString(files.newFile("keys.txt").toPath(), "a"));
        settings.put("input_delay_ms", 3);
        assertEquals(0x35, read(0x1ffff));
        assertEquals(0x31, read(0xfe000));
        device.reset();

        assertEquals(0xff, read(0x1ffff));
        assertEquals(0x01, bus.getValue().readPort(0x62) & 0x0f);
        assertEquals(0x77, read(0xfe000));
        assertTypedAtThirtyCycles();
    }

    @Test
    public void wrongBiosKeepsThePreviousOneAndIsReportedOnce() throws Exception {
        runMode = RunMode.GUI;
        dialogs.showError(contains("must have 8"), anyString());
        replay(dialogs);
        DeviceImpl device = createDevice();
        device.initialize();

        settings.put("firmware", createBios(100, 0x77));
        device.reset();
        device.reset();
        assertEquals(0x31, read(0xfe000));
        verify(dialogs);

        settings.put("firmware", createBios(8192, 0x78));
        device.reset();
        assertEquals(0x78, read(0xfe000));
    }

    @Test
    public void rejectsMemorySmallerThanOneMebibyte() throws Exception {
        expect(backing.peek(0xfffff)).andThrow(new IndexOutOfBoundsException());

        PluginInitializationException e =
                assertThrows(PluginInitializationException.class, createDevice()::initialize);

        assertTrue(e.getMessage().contains("1 MiB"));
    }

    @Test
    public void typesKeysAfterTheDelayAndAgainAfterReset() throws Exception {
        settings.put("input_file", Files.writeString(files.newFile("keys.txt").toPath(), "a"));
        settings.put("input_delay_ms", 3);
        DeviceImpl device = createDevice();
        device.initialize();

        assertTypedAtThirtyCycles();
        device.reset();
        assertTypedAtThirtyCycles();
    }

    @Test
    public void unlimitedCpuUsesTheClockOfTheRealComputer() throws Exception {
        frequency = Double.POSITIVE_INFINITY;
        video.setClockKhz(4773);

        createDevice().initialize();

        verify(video);
    }

    @Test
    public void readsFirmwareOfEachSupportedSize() throws Exception {
        for (int size : new int[]{8192, 16384, 32768, 40960, 65536}) {
            Path image = createBios(size, 0x55);

            assertArrayEquals(Files.readAllBytes(image), DeviceImpl.readFirmware(image));
        }
        for (int size : new int[]{16, 8191, 8193, 24576, 65537}) {
            Path image = createBios(size, 0x55);

            assertThrows(PluginInitializationException.class, () -> DeviceImpl.readFirmware(image));
        }
    }

    private void assertFails(String setting, Object value, String message) throws Exception {
        Object previous = settings.put(setting, value);
        reset(pool, backing, cpu, disk, video, pic);
        PluginInitializationException e =
                assertThrows(PluginInitializationException.class, createDevice()::initialize);
        assertTrue(e.getMessage(), e.getMessage().contains(message));
        settings.put(setting, previous);
    }

    private void assertTypedAtThirtyCycles() {
        bus.getValue().writePort(0x61, 0x40);
        bus.getValue().advance(29);
        assertEquals(0, bus.getValue().readPort(0x60));
        bus.getValue().advance(1);
        assertEquals(0x1e, bus.getValue().readPort(0x60));
    }

    @SuppressWarnings("unchecked")
    private DeviceImpl createDevice() throws Exception {
        pool.register(eq(MemoryContext.class), capture(memory));
        pool.register(eq(XtExpansionContext.class), isA(XtExpansionContext.class));
        pool.register(eq(Context8086.Bus.class), capture(bus));
        pool.register(eq(XtKeyboardContext.class), isA(XtKeyboardContext.class));
        expect(pool.getOrThrow(MemoryContext.class)).andStubReturn(backing);
        expect(pool.getOrThrow(Context8086.class)).andStubReturn(cpu);
        expect(pool.getOrThrow(PcDiskContext.class)).andStubReturn(disk);
        expect(pool.getOrThrow(VideoContext.class)).andStubReturn(video);
        expect(pool.getOrThrow(PicContext.class)).andStubReturn(pic);
        expect(pool.getOrThrow(PitContext.class)).andStubReturn(replayed(PitContext.class));
        expect(pool.getOrThrow(DmaContext.class)).andStubReturn(replayed(DmaContext.class));
        expect(pool.getOrThrow(FloppyContext.class)).andStubReturn(replayed(FloppyContext.class));
        expect(pool.getOrThrow(SpeakerContext.class)).andStubReturn(replayed(SpeakerContext.class));
        expect(pool.get(Coprocessor8087.class)).andStubReturn(Optional.ofNullable(coprocessor));
        expect(cpu.getTargetFrequencyKHz()).andStubReturn(frequency);
        expect(disk.optionRom()).andStubReturn(optionRom);
        expect(video.memoryAddress()).andStubReturn(0xb8000);
        expect(video.memorySize()).andStubReturn(0x4000);
        replay(pool, backing, cpu, disk, video, pic);

        ApplicationApi api = createNiceMock(ApplicationApi.class);
        expect(api.getContextPool()).andStubReturn(pool);
        expect(api.getRunMode()).andStubReturn(runMode);
        expect(api.getDialogs()).andStubReturn(dialogs);
        replay(api);
        return new DeviceImpl(17, api, createPluginSettings());
    }

    private static <T> T replayed(Class<T> type) {
        T mock = createNiceMock(type);
        replay(mock);
        return mock;
    }

    private PluginSettings createPluginSettings() {
        PluginSettings pluginSettings = createNiceMock(PluginSettings.class);
        expect(pluginSettings.getPath(anyString()))
                .andStubAnswer(() -> Optional.ofNullable((Path) settings.get((String) getCurrentArguments()[0])));
        expect(pluginSettings.getInt(anyString()))
                .andStubAnswer(() -> Optional.ofNullable((Integer) settings.get((String) getCurrentArguments()[0])));
        replay(pluginSettings);
        return pluginSettings;
    }

    private Path createBios(int size, int firstByte) throws IOException {
        byte[] image = new byte[size];
        image[0] = (byte) firstByte;
        image[size - 16] = (byte) 0xf4;
        return Files.write(files.newFile().toPath(), image);
    }

    private int read(int address) {
        return Byte.toUnsignedInt((Byte) memory.getValue().read(address));
    }
}
