/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static net.emustudio.plugins.device.pcdisk.TestSettings.settings;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();
    private final Map<String, Object> values = new HashMap<>();
    private final Dialogs dialogs = createMock(Dialogs.class);
    private RunMode runMode = RunMode.CLI_AUTO;
    private DeviceImpl device;

    @Before
    public void setUp() throws Exception {
        ContextPool contexts = createNiceMock(ContextPool.class);
        expect(contexts.getOrThrow(DmaContext.class)).andReturn(createNiceMock(DmaContext.class)).anyTimes();
        expect(contexts.getOrThrow(PicContext.class)).andReturn(createNiceMock(PicContext.class)).anyTimes();
        expect(contexts.getOrThrow(MemoryContext.class)).andReturn(createNiceMock(MemoryContext.class)).anyTimes();
        ApplicationApi api = createNiceMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(contexts).anyTimes();
        expect(api.getRunMode()).andStubAnswer(() -> runMode);
        expect(api.getDialogs()).andStubReturn(dialogs);
        replay(contexts, api);
        device = new DeviceImpl(0, api, settings(values));
    }

    @After
    public void tearDown() {
        device.destroy();
    }

    @Test
    public void optionRomIsLoaded() throws Exception {
        byte[] rom = optionRom();
        values.put("option_rom", Files.write(temporary.newFile().toPath(), rom));
        device.initialize();
        device.reset();
    }

    @Test
    public void invalidOptionRomIsRejected() throws Exception {
        byte[] wrongChecksum = optionRom();
        wrongChecksum[100]++;
        byte[] wrongHeader = optionRom();
        wrongHeader[0] = 0;
        byte[] tooLongDeclared = optionRom();
        tooLongDeclared[2] = 3;
        for (byte[] rom : new byte[][]{new byte[0], new byte[513], wrongHeader, tooLongDeclared, wrongChecksum}) {
            assertRejected("option_rom", Files.write(temporary.newFile().toPath(), rom));
        }
    }

    @Test
    public void computerStartsWithoutUnusableFiles() throws Exception {
        runMode = RunMode.GUI;
        values.put("option_rom", temporary.getRoot().toPath().resolve("missing.rom"));
        values.put("image_1", temporary.getRoot().toPath().resolve("missing.img"));
        dialogs.showError(contains("missing.rom"), anyString());
        dialogs.showError(contains("missing.img"), anyString());
        replay(dialogs);

        device.initialize();
        device.reset();

        verify(dialogs);
    }

    @Test
    public void imageNeedsOptionRom() {
        values.put("image_1", Path.of("disk.img"));
        var error = assertThrows(PluginInitializationException.class, device::initialize);
        assertTrue(error.getMessage(), error.getMessage().contains("option_rom"));
    }

    @Test
    public void computerStartsWithImageButWithoutOptionRom() throws Exception {
        runMode = RunMode.GUI;
        Path image = temporary.newFile("disk.img").toPath();
        try (RandomAccessFile file = new RandomAccessFile(image.toFile(), "rw")) {
            file.setLength((long) DiskGeometry.XEBEC_10.sectors * DiskDrive.SECTOR_BYTES);
        }
        values.put("image_0", image);
        dialogs.showError(contains("option_rom"), anyString());
        replay(dialogs);

        device.initialize();
        device.reset();

        verify(dialogs);
    }

    @Test
    public void invalidSettingsAreRejectedByName() {
        assertRejected("irq", 8);
        assertRejected("dma_channel", 4);
    }

    @Test
    public void deviceWithoutOptionRomCanBeUsed() throws Exception {
        device.initialize();
        device.reset();
    }

    private static byte[] optionRom() {
        byte[] rom = new byte[1024];
        rom[0] = 0x55;
        rom[1] = (byte) 0xAA;
        rom[2] = 2;
        rom[1023] = (byte) -(0x55 + 0xAA + 2);
        return rom;
    }

    private void assertRejected(String name, Object value) {
        values.put(name, value);
        var error = assertThrows(PluginInitializationException.class, device::initialize);
        assertTrue(error.getMessage(), error.getMessage().contains(name));
        values.remove(name);
    }
}
