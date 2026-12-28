/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.memory.MemoryContext;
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

import static org.easymock.EasyMock.capture;
import static org.easymock.EasyMock.createNiceMock;
import static org.easymock.EasyMock.eq;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.newCapture;
import static org.easymock.EasyMock.replay;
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

    // The files have a wrong size, so the message tells which one was read
    @SuppressWarnings("unchecked")
    private static String romError(Path rom) throws Exception {
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getString(DeviceImpl.MODEL)).andReturn(Optional.empty()).anyTimes();
        expect(settings.getString(DeviceImpl.TIMING)).andReturn(Optional.empty()).anyTimes();
        expect(settings.getList(DeviceImpl.ROMS, Path.class)).andReturn(Optional.of(List.of(rom)));
        MemoryContext<Byte> memory = createNiceMock(MemoryContext.class);
        expect(memory.getCellType()).andReturn(Byte.class).anyTimes();
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.getOrThrow(MemoryContext.class)).andReturn(memory);
        ApplicationApi api = createNiceMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        replay(settings, memory, pool, api);

        DeviceImpl device = new DeviceImpl(0L, api, settings);
        return assertThrows(PluginInitializationException.class, device::initialize).getMessage();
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
