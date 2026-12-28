/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88tap;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88tap.api.PaperTapeContext;
import org.easymock.Capture;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class DeviceImplTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final Capture<PaperTapeContext> tape = newCapture();
    private final TestSettings settings = new TestSettings();
    private Context8080 cpu;
    private ApplicationApi api;

    @Before
    public void setUp() throws Exception {
        cpu = createMock(Context8080.class);
        ContextPool pool = createMock(ContextPool.class);
        pool.register(eq(PaperTapeContext.class), capture(tape));
        expect(pool.getOrThrow(Context8080.class)).andReturn(cpu);
        api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        replay(pool);
    }

    @Test
    public void testTakenPortFailsInitializationAndDestroyFreesOnlyOwnPorts() {
        expect(cpu.attachDevice(eq(0x12), anyObject())).andReturn(true);
        expect(cpu.attachDevice(eq(0x13), anyObject())).andReturn(false);
        cpu.detachDevice(0x12);
        replay(cpu, api);

        DeviceImpl device = new DeviceImpl(0, api, settings);
        assertThrows(PluginInitializationException.class, device::initialize);
        device.destroy();
        verify(cpu);
    }

    @Test
    public void testTapesFromSettingsAreInsertedInAutomation() throws Exception {
        Path input = Files.write(folder.getRoot().toPath().resolve("in"), new byte[]{0x41});
        Path output = folder.getRoot().toPath().resolve("out");
        DeviceImpl device = createDevice(RunMode.CLI_AUTO, input, output);

        assertEquals(0x41, (byte) tape.getValue().read(0x13));
        tape.getValue().write(0x13, (byte) 0x42);
        device.destroy();
        assertArrayEquals(new byte[]{0x42}, Files.readAllBytes(output));
    }

    @Test
    public void testPunchDoesNotEraseTheOutputFileOutsideAutomation() throws Exception {
        Path input = Files.write(folder.getRoot().toPath().resolve("in"), new byte[]{0x41});
        Path output = Files.write(folder.getRoot().toPath().resolve("out"), new byte[]{0x43});
        createDevice(RunMode.GUI, input, output).destroy();

        assertEquals(Optional.empty(), tape.getValue().getReaderPath());
        assertArrayEquals(new byte[]{0x43}, Files.readAllBytes(output));
    }

    private DeviceImpl createDevice(RunMode runMode, Path input, Path output) throws Exception {
        settings.with(DeviceImpl.INPUT_FILE, input).with(DeviceImpl.OUTPUT_FILE, output);
        expect(api.getRunMode()).andReturn(runMode).anyTimes();
        expect(cpu.attachDevice(anyInt(), anyObject())).andReturn(true).times(2);
        cpu.detachDevice(anyInt());
        expectLastCall().times(2);
        replay(cpu, api);
        DeviceImpl device = new DeviceImpl(0, api, settings);
        device.initialize();
        return device;
    }
}
