/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcserial;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.device.DeviceContext.ReadState;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.plugins.device.ibmxt.api.XtExpansionContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.easymock.Capture;
import org.junit.Before;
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
    private static final int CLOCK_KHZ = 4773;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Map<String, Object> settings = new HashMap<>();
    private final Capture<XtExpansionContext.PortDevice> uart = newCapture();
    private final XtExpansionContext expansion = mock(XtExpansionContext.class);
    private final XtExpansionContext.Attachment attachment = mock(XtExpansionContext.Attachment.class);
    @SuppressWarnings("unchecked")
    private final DeviceContext<Byte> terminal = mock(DeviceContext.class);
    private final Dialogs dialogs = mock(Dialogs.class);
    private RunMode runMode = RunMode.CLI_AUTO;
    private boolean terminalConnected;

    @Before
    public void setUp() {
        expect(terminal.getDataType()).andStubReturn(Byte.class);
    }

    @Test
    public void filesAreReadAgainAfterResetAndOutputIsSaved() throws Exception {
        Path input = Files.write(folder.newFile().toPath(), new byte[]{(byte) 0xF0, 0x41});
        Path output = folder.getRoot().toPath().resolve("output.bin");
        settings.put("mode", "FILES");
        settings.put("input_file", input);
        settings.put("output_file", output);
        expect(expansion.attach(eq(0x3F8), eq(8), capture(uart))).andReturn(attachment);
        attachment.close();
        DeviceImpl device = createDevice();
        device.initialize();

        assertEquals(0xF0, receive());
        assertEquals(0x41, receive());
        device.reset();
        assertEquals(0xF0, receive());
        transmit(0x5A);
        device.destroy();

        assertArrayEquals(new byte[]{0x5A}, Files.readAllBytes(output));
        verify(expansion, attachment);
    }

    @Test
    public void outputCannotBeTheInputFile() throws Exception {
        byte[] data = {0x41};
        Path input = Files.write(folder.newFile().toPath(), data);
        settings.put("mode", "FILES");
        settings.put("input_file", input);
        settings.put("output_file", input.getParent().resolve(".").resolve(input.getFileName()));

        PluginInitializationException e =
                assertThrows(PluginInitializationException.class, createDevice()::initialize);

        assertTrue(e.getMessage(), e.getMessage().contains("different files"));
        assertArrayEquals(data, Files.readAllBytes(input));
    }

    @Test
    public void withoutUsableFilesPortIsDisconnected() throws Exception {
        runMode = RunMode.GUI;
        settings.put("mode", "FILES");
        settings.put("input_file", folder.getRoot().toPath().resolve("missing.bin"));
        expect(expansion.attach(eq(0x3F8), eq(8), capture(uart))).andReturn(attachment);
        attachment.close();
        dialogs.showError(contains("missing.bin"), anyString());
        replay(dialogs);
        DeviceImpl device = createDevice();
        device.initialize();
        device.reset();

        assertEquals(0, uart.getValue().read(6));
        device.destroy();

        verify(dialogs, attachment);
    }

    @Test
    public void terminalIsReadOnlyWhenItHasAByte() throws Exception {
        terminalConnected = true;
        settings.put("port", "COM2");
        expect(expansion.attach(eq(0x2F8), eq(8), capture(uart))).andReturn(attachment);
        expect(terminal.getReadState(0)).andReturn(ReadState.WAITING);
        expect(terminal.getReadState(0)).andReturn(ReadState.READY);
        expect(terminal.read(0)).andReturn((byte) 0xE9);
        expect(terminal.getReadState(0)).andStubReturn(ReadState.WAITING);
        terminal.write(0, (byte) 0x5A);
        createDevice().initialize();

        assertEquals(0, receive());
        assertEquals(0xE9, receive());
        transmit(0x5A);

        verify(expansion, terminal);
    }

    @Test
    public void loopbackReceivesTransmittedBytes() throws Exception {
        settings.put("mode", "LOOPBACK");
        expect(expansion.attach(eq(0x3F8), eq(8), capture(uart))).andReturn(attachment);
        createDevice().initialize();

        assertEquals(0, receive());
        transmit(0x5A);

        assertEquals(0x5A, receive());
    }

    @Test
    public void withoutTerminalThereIsNoCarrier() throws Exception {
        expect(expansion.attach(eq(0x3F8), eq(8), capture(uart))).andReturn(attachment);
        createDevice().initialize();

        assertEquals(0, uart.getValue().read(6));
    }

    @Test
    public void unknownPortIsRejected() throws Exception {
        settings.put("port", "COM3");

        PluginInitializationException e =
                assertThrows(PluginInitializationException.class, createDevice()::initialize);

        assertTrue(e.getMessage(), e.getMessage().contains("COM3"));
    }

    @Test
    public void connectedDeviceIsNamedByTheDescriptorInItsJar() {
        assertEquals(Optional.of("8259A PIC"), DeviceImpl.findPluginTitle(PicContext.class));
        assertEquals(Optional.empty(), DeviceImpl.findPluginTitle(DeviceImplTest.class));
        assertEquals(Optional.empty(), DeviceImpl.findPluginTitle(String.class));
    }

    private int receive() {
        uart.getValue().write(3, 0x83);
        uart.getValue().write(0, 1);
        uart.getValue().write(3, 3);
        uart.getValue().advance(1_000, CLOCK_KHZ);
        return uart.getValue().read(0);
    }

    private void transmit(int data) {
        uart.getValue().write(0, data);
        uart.getValue().advance(1_000, CLOCK_KHZ);
    }

    private DeviceImpl createDevice() throws Exception {
        PicContext pic = niceMock(PicContext.class);
        ContextPool pool = niceMock(ContextPool.class);
        expect(pool.getOrThrow(XtExpansionContext.class)).andStubReturn(expansion);
        expect(pool.getOrThrow(PicContext.class)).andStubReturn(pic);
        expect(pool.get(DeviceContext.class)).andStubReturn(terminalConnected ? Optional.of(terminal) : Optional.empty());
        ApplicationApi api = niceMock(ApplicationApi.class);
        expect(api.getContextPool()).andStubReturn(pool);
        expect(api.getRunMode()).andStubReturn(runMode);
        expect(api.getDialogs()).andStubReturn(dialogs);
        PluginSettings pluginSettings = niceMock(PluginSettings.class);
        expect(pluginSettings.getString(anyString()))
                .andStubAnswer(() -> Optional.ofNullable((String) settings.get((String) getCurrentArguments()[0])));
        expect(pluginSettings.getPath(anyString()))
                .andStubAnswer(() -> Optional.ofNullable((Path) settings.get((String) getCurrentArguments()[0])));
        replay(pic, pool, api, pluginSettings, expansion, attachment, terminal);
        return new DeviceImpl(7, api, pluginSettings);
    }
}
