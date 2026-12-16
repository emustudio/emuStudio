/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcserial;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.ibmxt.api.XtExpansionContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.easymock.Capture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    private static final long PLUGIN_ID = 7;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static int receive(XtExpansionContext.PortDevice uart) {
        uart.write(3, 0x83);
        uart.write(0, 1);
        uart.write(3, 3);
        uart.advance(1_000, 4_773);
        return uart.read(0);
    }

    @Test
    public void filesModeReceivesInputRewindsItOnResetAndSavesOutput() throws Exception {
        var input = Files.write(folder.newFile().toPath(), new byte[]{(byte) 0xf0, 0x41});
        var output = folder.getRoot().toPath().resolve("output.bin");
        PluginSettings settings = mock(PluginSettings.class);
        expect(settings.getString("mode")).andStubReturn(Optional.of("FILES"));
        expect(settings.getString("inputFileName")).andStubReturn(Optional.of(input.toString()));
        expect(settings.getString("outputFileName")).andStubReturn(Optional.of(output.toString()));
        expect(settings.getString(anyString())).andStubReturn(Optional.empty());
        XtExpansionContext expansion = mock(XtExpansionContext.class);
        Capture<XtExpansionContext.PortDevice> uart = newCapture();
        XtExpansionContext.Attachment attachment = mock(XtExpansionContext.Attachment.class);
        expect(expansion.attach(eq(0x3f8), eq(8), capture(uart))).andReturn(attachment);
        attachment.close();
        ContextPool contexts = niceMock(ContextPool.class);
        contexts.register(eq(PLUGIN_ID), anyObject(DeviceContext.class), eq(DeviceContext.class));
        expect(contexts.get(PLUGIN_ID, XtExpansionContext.class)).andReturn(expansion);
        PicContext pic = niceMock(PicContext.class);
        expect(contexts.get(PLUGIN_ID, PicContext.class)).andReturn(pic);
        ApplicationApi api = mock(ApplicationApi.class);
        expect(api.getContextPool()).andStubReturn(contexts);
        replay(settings, expansion, attachment, contexts, pic, api);

        var device = new DeviceImpl(PLUGIN_ID, api, settings);
        device.initialize();
        assertEquals(0xf0, receive(uart.getValue()));
        assertEquals(0x41, receive(uart.getValue()));
        device.reset();
        assertEquals(0xf0, receive(uart.getValue()));
        uart.getValue().write(0, 0x5a);
        uart.getValue().advance(1_000, 4_773);
        device.destroy();

        assertArrayEquals(new byte[]{0x5a}, Files.readAllBytes(output));
        verify(expansion, attachment);
    }

    @Test
    public void filesModeRejectsOutputThatIsTheInputFile() throws Exception {
        byte[] data = {0x41};
        var input = Files.write(folder.newFile().toPath(), data);
        var sameFile = input.getParent().resolve(".").resolve(input.getFileName());
        PluginSettings settings = mock(PluginSettings.class);
        expect(settings.getString("mode")).andStubReturn(Optional.of("FILES"));
        expect(settings.getString("inputFileName")).andStubReturn(Optional.of(input.toString()));
        expect(settings.getString("outputFileName")).andStubReturn(Optional.of(sameFile.toString()));
        expect(settings.getString(anyString())).andStubReturn(Optional.empty());
        ContextPool contexts = niceMock(ContextPool.class);
        ApplicationApi api = mock(ApplicationApi.class);
        expect(api.getContextPool()).andStubReturn(contexts);
        replay(settings, contexts, api);

        var device = new DeviceImpl(PLUGIN_ID, api, settings);
        var error = assertThrows(PluginInitializationException.class, device::initialize);

        assertTrue(error.getMessage(), error.getMessage().endsWith("Serial input and output must use different files"));
        assertArrayEquals(data, Files.readAllBytes(input));
    }
}
