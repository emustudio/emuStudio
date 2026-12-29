/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static net.emustudio.plugins.device.pcfloppy.TestSettings.settings;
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
    public void configuredImagesAreMountedAndReleased() throws Exception {
        Path image = Files.write(temporary.newFile().toPath(), new byte[160 * 1024]);
        values.put("image_b", image);
        values.put("read_only_b", false);
        device.initialize();
        device.reset();

        try (DiskDrive other = new DiskDrive(TestSettings.emptySettings(), 0)) {
            assertThrows(IOException.class, () -> other.selectMedia(image, false));
            device.destroy();
            other.selectMedia(image, false);
        }
    }

    @Test
    public void relativeImageIsInMediaDirectory() {
        String home = System.getProperty("emustudio.home");
        System.setProperty("emustudio.home", temporary.getRoot().toString());
        try {
            assertEquals(temporary.getRoot().toPath().resolve("media").resolve("dos.img"),
                    DeviceImpl.inMedia(Path.of("dos.img")));
        } finally {
            if (home == null) {
                System.clearProperty("emustudio.home");
            } else {
                System.setProperty("emustudio.home", home);
            }
        }
    }

    @Test
    public void computerStartsWithoutUnusableImage() throws Exception {
        runMode = RunMode.GUI;
        values.put("image_a", temporary.getRoot().toPath().resolve("missing.img"));
        dialogs.showError(contains("missing.img"), anyString());
        replay(dialogs);

        device.initialize();
        device.reset();

        verify(dialogs);
    }

    @Test
    public void invalidSettingsAreRejectedByName() {
        assertRejected("irq", 8);
        assertRejected("dma_channel", 4);
        assertRejected("image_c", Path.of("/nonexistent/disk.img"));
    }

    private void assertRejected(String name, Object value) {
        values.put(name, value);
        var error = assertThrows(PluginInitializationException.class, device::initialize);
        assertTrue(error.getMessage(), error.getMessage().contains(name));
        values.remove(name);
    }
}
