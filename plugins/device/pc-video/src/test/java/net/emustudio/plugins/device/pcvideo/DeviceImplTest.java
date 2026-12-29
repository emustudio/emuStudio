/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;
import org.easymock.Capture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static net.emustudio.plugins.device.pcvideo.VideoTestMemory.videoMemory;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();
    private final Capture<VideoContext> video = newCapture();

    @Test
    public void automationSavesTheTextOfTheScreen() throws Exception {
        assertEquals("A\n" + "\n".repeat(24), textAfterDestroy("CGA", 0xb8000, 0x3d8, 0));
        assertEquals(" ".repeat(79) + "A\n" + "\n".repeat(24), textAfterDestroy("MDA", 0xb0000, 0x3b8, 158));
    }

    @Test
    public void textIsNotSavedWithoutAutomation() throws Exception {
        Path output = temporary.getRoot().toPath().resolve("screen.txt");
        DeviceImpl device = device("CGA", output, RunMode.GUI, new byte[16384], 0xb8000);
        device.initialize();
        device.destroy();
        assertFalse(Files.exists(output));
    }

    @Test
    public void unknownAdapterIsRejected() throws Exception {
        DeviceImpl device = device("VGA", null, RunMode.CLI_AUTO, new byte[0], 0);
        var error = assertThrows(PluginInitializationException.class, device::initialize);
        assertTrue(error.getMessage(), error.getMessage().contains("display"));
    }

    private String textAfterDestroy(String adapter, int address, int modePort, int position) throws Exception {
        Path output = temporary.getRoot().toPath().resolve(adapter + ".txt");
        byte[] vram = new byte[16384];
        vram[position] = 'A';
        DeviceImpl device = device(adapter, output, RunMode.CLI_AUTO, vram, address);
        device.initialize();
        video.getValue().write(modePort, 0x09);
        device.destroy();
        return Files.readString(output);
    }

    private DeviceImpl device(String adapter, Path output, RunMode runMode, byte[] vram, int address) throws Exception {
        video.reset();
        ContextPool contexts = createMock(ContextPool.class);
        contexts.register(eq(VideoContext.class), capture(video));
        expect(contexts.getOrThrow(MemoryContext.class)).andStubReturn(videoMemory(address, vram));
        expect(contexts.get(XtKeyboardContext.class)).andStubReturn(Optional.empty());
        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andStubReturn(contexts);
        expect(api.getRunMode()).andStubReturn(runMode);
        PluginSettings settings = createMock(PluginSettings.class);
        expect(settings.getString("display")).andStubReturn(Optional.of(adapter));
        expect(settings.getBoolean("cga_flicker")).andStubReturn(Optional.empty());
        expect(settings.getPath("output_file")).andStubReturn(Optional.ofNullable(output));
        replay(contexts, api, settings);
        return new DeviceImpl(0, api, settings);
    }
}
