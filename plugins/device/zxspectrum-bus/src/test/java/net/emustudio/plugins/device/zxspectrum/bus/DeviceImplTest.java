/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import org.easymock.Capture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.easymock.EasyMock.anyInt;
import static org.easymock.EasyMock.anyObject;
import static org.easymock.EasyMock.anyString;
import static org.easymock.EasyMock.capture;
import static org.easymock.EasyMock.contains;
import static org.easymock.EasyMock.createMock;
import static org.easymock.EasyMock.createNiceMock;
import static org.easymock.EasyMock.eq;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.newCapture;
import static org.easymock.EasyMock.replay;
import static org.easymock.EasyMock.verify;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class DeviceImplTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testTimingIsChosenByModel() throws Exception {
        assertEquals(0, screenDelay(ModelProfile.ZX_SPECTRUM_48K, "model"));
        assertEquals(1, screenDelay(ModelProfile.ZX_SPECTRUM_128K, "model"));
        assertEquals(1, screenDelay(ModelProfile.ZX_SPECTRUM_PLUS_2, "model"));
        assertEquals(0, screenDelay(ModelProfile.ZX_SPECTRUM_PLUS_3, "model"));
        assertEquals("The setting is missing", 1, screenDelay(ModelProfile.ZX_SPECTRUM_128K, null));
    }

    @Test
    public void testTimingOverridesTheModel() throws Exception {
        assertEquals(1, screenDelay(ModelProfile.ZX_SPECTRUM_48K, "late"));
        assertEquals(0, screenDelay(ModelProfile.ZX_SPECTRUM_128K, "early"));
    }

    @Test
    public void testRelativeRomIsInMediaAndAbsoluteIsKept() throws Exception {
        Path media = folder.newFolder("media", "zx-spectrum").toPath().resolve("48.rom");
        Files.write(media, new byte[1]);
        Path absolute = Files.write(folder.getRoot().toPath().resolve("my.rom"), new byte[2]);
        String home = System.getProperty("emustudio.home");
        System.setProperty("emustudio.home", folder.getRoot().toString());
        try {
            assertTrue(romError(Path.of("zx-spectrum", "48.rom")).contains(media + " must have"));
            assertTrue(romError(absolute).contains(absolute + " must have"));
        } finally {
            if (home == null) {
                System.clearProperty("emustudio.home");
            } else {
                System.setProperty("emustudio.home", home);
            }
        }
    }

    @Test
    public void testUnusableRomIsAnEmptySocket() throws Exception {
        Capture<ZxSpectrumBus> bus = newCapture();
        Dialogs dialogs = createMock(Dialogs.class);
        dialogs.showError(contains("missing.rom"), anyString());
        replay(dialogs);

        DeviceImpl device = createDevice(folder.getRoot().toPath().resolve("missing.rom"), RunMode.GUI, dialogs, bus);
        device.initialize();
        device.reset();

        assertEquals(Byte.valueOf((byte) 0xFF), bus.getValue().peek(0));
        verify(dialogs);
    }

    // The files have a wrong size, so the message tells which one was read
    private static String romError(Path rom) throws Exception {
        DeviceImpl device = createDevice(rom, RunMode.CLI_AUTO, null, newCapture());
        return assertThrows(PluginInitializationException.class, device::initialize).getMessage();
    }

    @SuppressWarnings("unchecked")
    private static DeviceImpl createDevice(Path rom, RunMode runMode, Dialogs dialogs, Capture<ZxSpectrumBus> bus)
            throws Exception {
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getString(DeviceImpl.MODEL)).andReturn(Optional.empty()).anyTimes();
        expect(settings.getString(DeviceImpl.TIMING)).andReturn(Optional.empty()).anyTimes();
        expect(settings.getList(DeviceImpl.ROMS, Path.class)).andReturn(Optional.of(List.of(rom)));
        MemoryContext<Byte> memory = createNiceMock(MemoryContext.class);
        expect(memory.getCellType()).andReturn(Byte.class).anyTimes();
        ContextZ80 cpu = createNiceMock(ContextZ80.class);
        expect(cpu.isPassedCyclesSupported()).andStubReturn(true);
        expect(cpu.attachDevice(anyInt(), anyObject())).andStubReturn(true);
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.getOrThrow(MemoryContext.class)).andReturn(memory);
        expect(pool.getOrThrow(ContextZ80.class)).andStubReturn(cpu);
        pool.register(eq(ZxSpectrumBus.class), capture(bus));
        ApplicationApi api = createNiceMock(ApplicationApi.class);
        expect(api.getRunMode()).andStubReturn(runMode);
        expect(api.getDialogs()).andStubReturn(dialogs);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        replay(settings, memory, cpu, pool, api);

        return new DeviceImpl(0L, api, settings);
    }

    private static int screenDelay(ModelProfile model, String timing) throws Exception {
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getString(DeviceImpl.MODEL)).andReturn(Optional.of(model.name())).anyTimes();
        expect(settings.getString(DeviceImpl.TIMING)).andReturn(Optional.ofNullable(timing)).anyTimes();
        ContextPool pool = createNiceMock(ContextPool.class);
        Capture<ZxSpectrumBus> bus = newCapture();
        pool.register(eq(ZxSpectrumBus.class), capture(bus));
        ApplicationApi api = createNiceMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        replay(settings, pool, api);

        new DeviceImpl(0L, api, settings);
        return bus.getValue().getFrameCycle() - bus.getValue().getScreenCycle();
    }
}
