/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.brainduck.BrainCPUContext;
import org.easymock.Capture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    private static final long PLUGIN_ID = 7;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final ContextPool contextPool = niceMock(ContextPool.class);
    private final Capture<Context> registeredContext = newCapture();
    private final RecordingDevice connectedDevice = new RecordingDevice();

    @Test
    public void headlessTerminalTypesInputFileToConnectedDevice() throws Exception {
        Path input = Files.writeString(folder.getRoot().toPath().resolve("keys.in"), "hi");
        withoutCpu();
        DeviceImpl device = createDevice(headlessSettings().with("inputFileName", input.toString()));

        device.initialize();

        assertEquals("hi", connectedDevice.received());
    }

    @SuppressWarnings("unchecked")
    @Test
    public void headlessTerminalWritesGuestOutputToOutputFile() throws Exception {
        Path output = folder.getRoot().toPath().resolve("screen.out");
        DeviceImpl device = createDevice(headlessSettings().with("outputFileName", output.toString()));
        DeviceContext<Byte, Byte> terminal = (DeviceContext<Byte, Byte>) registeredContext.getValue();

        terminal.writeData(0, (byte) 'o');
        terminal.writeData(0, (byte) 'k');
        device.destroy();

        assertEquals("ok", Files.readString(output));
    }

    @Test
    public void terminalAttachesItselfToBrainCpu() throws Exception {
        BrainCPUContext cpu = mock(BrainCPUContext.class);
        Capture<DeviceContext<Byte, Byte>> attached = newCapture();
        cpu.attachDevice(capture(attached));
        expect(contextPool.get(PLUGIN_ID, BrainCPUContext.class)).andReturn(cpu);
        replay(cpu);
        DeviceImpl device = createDevice(TestSettings.gui());

        device.initialize();

        assertSame(registeredContext.getValue(), attached.getValue());
    }

    @Test
    public void missingDefaultInputFileIsIgnored() throws Exception {
        withoutCpu();
        DeviceImpl device = createDevice(headlessSettings());

        device.initialize();

        assertEquals("", connectedDevice.received());
    }

    @Test
    public void missingConfiguredInputFileIsRejected() throws Exception {
        Path missing = folder.getRoot().toPath().resolve("missing.in");
        withoutCpu();
        DeviceImpl device = createDevice(headlessSettings().with("inputFileName", missing.toString()));

        assertThrows(IllegalArgumentException.class, device::initialize);
    }

    @Test
    public void pluginDescriptorIsKnown() {
        DeviceImpl device = createDevice(TestSettings.gui());

        assertNotEquals("(unknown)", device.getPluginDescriptor().version());
        assertNotEquals("(unknown)", device.getPluginDescriptor().copyright());
    }

    private TestSettings headlessSettings() {
        return TestSettings.headless()
                .with("outputFileName", folder.getRoot().toPath().resolve("default.out").toString());
    }

    private void withoutCpu() throws ContextNotFoundException {
        expect(contextPool.get(PLUGIN_ID, BrainCPUContext.class)).andThrow(new ContextNotFoundException("no CPU"));
        expect(contextPool.getDevice(PLUGIN_ID, Byte.class, Byte.class)).andReturn(connectedDevice);
    }

    private DeviceImpl createDevice(TestSettings settings) {
        contextPool.register(eq(PLUGIN_ID), capture(registeredContext), eq(DeviceContext.class));
        replay(contextPool);
        ApplicationApi applicationApi = niceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(contextPool).anyTimes();
        expect(applicationApi.getDialogs()).andReturn(niceMock(Dialogs.class)).anyTimes();
        replay(applicationApi);
        return new DeviceImpl(PLUGIN_ID, applicationApi, settings);
    }
}
