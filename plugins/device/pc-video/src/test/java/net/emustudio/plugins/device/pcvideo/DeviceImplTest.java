/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import org.easymock.Capture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletionException;

import static net.emustudio.plugins.device.pcvideo.VideoTestMemory.videoMemory;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    @Rule
    public final TemporaryFolder output = new TemporaryFolder();

    @Test
    public void automationExportsTheDefaultCgaDisplayAsPngAndText() throws Exception {
        Path screenshot = output.getRoot().toPath().resolve("screen.png");
        Path textDump = output.getRoot().toPath().resolve("screen.txt");
        byte[] vram = new byte[16_384];
        vram[0] = 'A';
        vram[1] = 0x0f;
        vram[2] = ' ';
        vram[3] = 0x10; // Blue background in the second cell.
        DeviceFixture fixture = new DeviceFixture(null, screenshot, textDump, videoMemory(0xb8000, vram));

        // The guest enables text through the registered adapter before automation stops.
        fixture.device.initialize();
        fixture.video.writeData(0x3d8, 0x08);
        fixture.device.stopAutomation().join();

        assertEquals("A\n" + "\n".repeat(24), Files.readString(textDump));
        BufferedImage image = ImageIO.read(screenshot.toFile());
        assertNotNull("Readable PNG", image);
        assertEquals(640, image.getWidth());
        assertEquals(400, image.getHeight());
        assertEquals(0xff0000aa, image.getRGB(16, 0));
    }

    @Test
    public void automationCanExportMdaTextWithoutAScreenshotPath() throws Exception {
        Path textDump = output.getRoot().toPath().resolve("screen.txt");
        byte[] vram = new byte[4_096];
        vram[158] = 'Z';
        DeviceFixture fixture = new DeviceFixture("MDA", null, textDump, videoMemory(0xb0000, vram));
        fixture.device.initialize();
        fixture.video.writeData(0x3b8, 0x08);

        fixture.device.stopAutomation().join();

        assertEquals(" ".repeat(79) + "Z\n" + "\n".repeat(24), Files.readString(textDump));
    }

    @Test
    public void automationReportsTextWriteFailureThroughTheFuture() throws Exception {
        Path textDump = output.getRoot().toPath().resolve("missing/screen.txt");
        byte[] vram = new byte[16_384];
        DeviceFixture fixture = new DeviceFixture("CGA", null, textDump, videoMemory(0xb8000, vram));
        fixture.device.initialize();
        fixture.video.writeData(0x3d8, 0x08);

        CompletionException failure = assertThrows(CompletionException.class,
                () -> fixture.device.stopAutomation().join());

        assertTrue("Expected a missing parent directory", failure.getCause() instanceof NoSuchFileException);
        assertFalse(Files.exists(textDump));
    }

    @Test
    public void initializationRejectsAnUnrecognizedAdapter() throws Exception {
        DeviceFixture fixture = new DeviceFixture("VGA", null, null, null);

        PluginInitializationException failure = assertThrows(PluginInitializationException.class,
                fixture.device::initialize);

        assertEquals("display must be CGA or MDA", failure.getMessage());
    }

    private static final class DeviceFixture {
        private final DeviceImpl device;
        private final VideoContext video;

        private DeviceFixture(String adapter, Path screenshot, Path textDump, MemoryContext<Byte> memory)
                throws ContextNotFoundException {
            long pluginId = 42;
            Capture<Context> registered = newCapture();
            ContextPool contexts = mock(ContextPool.class);
            contexts.register(eq(pluginId), capture(registered), eq(VideoContext.class));
            if (memory != null) {
                expect(contexts.getMemory(pluginId, Byte.class)).andReturn(memory);
            }
            ApplicationApi api = mock(ApplicationApi.class);
            expect(api.getContextPool()).andReturn(contexts).anyTimes();
            PluginSettings settings = mock(PluginSettings.class);
            expect(settings.getString("display")).andReturn(Optional.ofNullable(adapter));
            expect(settings.getString("screenFileName")).andStubReturn(Optional.ofNullable(screenshot).map(Path::toString));
            expect(settings.getString("screenTextFileName")).andStubReturn(Optional.ofNullable(textDump).map(Path::toString));
            replay(contexts, api, settings);

            device = new DeviceImpl(pluginId, api, settings);
            video = (VideoContext) registered.getValue();
        }
    }
}
