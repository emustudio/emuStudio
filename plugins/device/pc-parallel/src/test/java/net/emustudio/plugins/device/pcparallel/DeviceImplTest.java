/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcparallel;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.plugins.device.ibmxt.api.XtExpansionContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.easymock.Capture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Map<String, Object> settings = new HashMap<>();
    private final XtExpansionContext expansion = mock(XtExpansionContext.class);
    private final Dialogs dialogs = mock(Dialogs.class);
    private RunMode runMode = RunMode.CLI_AUTO;

    @Test
    public void onlyInstalledPortsAreAttachedAndOutputIsAppended() throws Exception {
        Path output = Files.write(folder.newFile().toPath(), new byte[]{'A'});
        settings.put("enabled_3bc", false);
        settings.put("enabled_278", false);
        settings.put("output_file_378", output);
        XtExpansionContext.Attachment attachment = mock(XtExpansionContext.Attachment.class);
        Capture<XtExpansionContext.PortDevice> printer = newCapture();
        expect(expansion.attach(eq(0x378), eq(3), capture(printer))).andReturn(attachment);
        attachment.close();
        replay(attachment);
        DeviceImpl device = createDevice();
        device.initialize();

        printer.getValue().write(0, 'B');
        printer.getValue().write(2, 0x0D);
        device.destroy();

        assertArrayEquals(new byte[]{'A', 'B'}, Files.readAllBytes(output));
        verify(expansion, attachment);
    }

    @Test
    public void portsCannotShareAFile() throws Exception {
        Path output = folder.getRoot().toPath().resolve("printer.raw");
        settings.put("output_file_378", output);
        settings.put("output_file_278", output.getParent().resolve(".").resolve(output.getFileName()));
        expect(expansion.attach(anyInt(), eq(3), anyObject())).andStubReturn(niceMock(XtExpansionContext.Attachment.class));
        DeviceImpl device = createDevice();

        PluginInitializationException e = assertThrows(PluginInitializationException.class, device::initialize);
        device.destroy();

        assertTrue(e.getMessage(), e.getMessage().contains("output_file_278"));
    }

    @Test
    public void printerWorksWithoutUnusableFile() throws Exception {
        runMode = RunMode.GUI;
        settings.put("enabled_3bc", false);
        settings.put("enabled_278", false);
        settings.put("output_file_378", folder.getRoot().toPath().resolve("missing").resolve("printer.raw"));
        Capture<XtExpansionContext.PortDevice> printer = newCapture();
        expect(expansion.attach(eq(0x378), eq(3), capture(printer)))
                .andReturn(niceMock(XtExpansionContext.Attachment.class));
        dialogs.showError(contains("output_file_378"), anyString());
        replay(dialogs);
        DeviceImpl device = createDevice();
        device.initialize();

        printer.getValue().write(0, 'B');
        printer.getValue().write(2, 0x0D);
        device.destroy();

        verify(dialogs);
    }

    private DeviceImpl createDevice() throws Exception {
        PicContext pic = niceMock(PicContext.class);
        ContextPool pool = niceMock(ContextPool.class);
        expect(pool.getOrThrow(XtExpansionContext.class)).andStubReturn(expansion);
        expect(pool.getOrThrow(PicContext.class)).andStubReturn(pic);
        ApplicationApi api = niceMock(ApplicationApi.class);
        expect(api.getContextPool()).andStubReturn(pool);
        expect(api.getRunMode()).andStubReturn(runMode);
        expect(api.getDialogs()).andStubReturn(dialogs);
        PluginSettings pluginSettings = niceMock(PluginSettings.class);
        expect(pluginSettings.getBoolean(anyString()))
                .andStubAnswer(() -> Optional.ofNullable((Boolean) settings.get((String) getCurrentArguments()[0])));
        expect(pluginSettings.getPath(anyString()))
                .andStubAnswer(() -> Optional.ofNullable((Path) settings.get((String) getCurrentArguments()[0])));
        replay(pic, pool, api, pluginSettings, expansion);
        return new DeviceImpl(7, api, pluginSettings);
    }
}
