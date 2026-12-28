/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class DeviceImplTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final List<PassedCyclesListener> listeners = new ArrayList<>();
    private final List<Byte> written = new ArrayList<>();
    private Path tape;

    @Before
    public void setUp() throws IOException {
        tape = TapeFiles.writeTap(folder.getRoot().toPath().resolve("tape.tap"), 0xFF, 1);
    }

    @Test
    public void testInputFileIsPlayedAfterResetInAutomation() throws Exception {
        DeviceImpl device = createDevice(RunMode.CLI_AUTO, Map.of("input_file", tape));
        device.initialize();
        passOneCycle();
        assertTrue(written.isEmpty());
        device.reset();
        passOneCycle();
        assertEquals(1, written.size());

        device.destroy();
        assertTrue(listeners.isEmpty());
    }

    @Test
    public void testRelativeTapesAreInMedia() throws Exception {
        Path directory = folder.newFolder("media", "zx-spectrum").toPath();
        Files.copy(tape, directory.resolve("tape.tap"));
        String home = System.getProperty("emustudio.home");
        System.setProperty("emustudio.home", folder.getRoot().toString());
        try {
            for (Map<String, Object> values : List.<Map<String, Object>>of(
                    Map.of("input_file", Path.of("zx-spectrum", "tape.tap")),
                    Map.of("automation_events", List.of("LOAD_TAPE:zx-spectrum/tape.tap", "PLAY")))) {
                written.clear();
                DeviceImpl device = createDevice(RunMode.CLI_AUTO, values);
                device.initialize();
                device.reset();
                passOneCycle();
                assertEquals(1, written.size());
                device.destroy();
            }
        } finally {
            if (home == null) {
                System.clearProperty("emustudio.home");
            } else {
                System.setProperty("emustudio.home", home);
            }
        }
    }

    @Test
    public void testNothingIsPlayedWithoutAutomation() throws Exception {
        DeviceImpl device = createDevice(RunMode.GUI, Map.of("input_file", tape));
        device.initialize();
        device.reset();
        passOneCycle();
        assertTrue(written.isEmpty());
    }

    @Test
    public void testInvalidSettingsAreReported() {
        assertInvalid("input_file", Map.of("input_file", tape.resolveSibling("missing.tap")));
        assertInvalid("input_file", Map.of("input_file", tape, "automation_events", List.of("PLAY")));
        assertInvalid("automation_events", Map.of("automation_events", List.of("LOAD_TAPE:missing.tap")));
        assertInvalid("automation_events", Map.of("automation_events", List.of("PLAY", "nothing")));
    }

    private void assertInvalid(String setting, Map<String, Object> settings) {
        DeviceImpl device = createDevice(RunMode.CLI_AUTO, settings);
        String message = assertThrows(PluginInitializationException.class, device::initialize).getMessage();
        assertTrue(message, message.contains(setting + ":"));
    }

    private void passOneCycle() {
        listeners.forEach(listener -> listener.passedCycles(1));
    }

    @SuppressWarnings("unchecked")
    private DeviceImpl createDevice(RunMode runMode, Map<String, Object> values) {
        ZxSpectrumBus bus = createNiceMock(ZxSpectrumBus.class);
        bus.addPassedCyclesListener(anyObject());
        expectLastCall().andAnswer(() -> listeners.add(getCurrentArgument(0))).anyTimes();
        bus.removePassedCyclesListener(anyObject());
        expectLastCall().andAnswer(() -> listeners.remove((PassedCyclesListener) getCurrentArgument(0))).anyTimes();
        DeviceContext<Byte> earLine = createNiceMock(DeviceContext.class);
        earLine.write(anyInt(), anyByte());
        expectLastCall().andAnswer(() -> written.add(getCurrentArgument(1))).anyTimes();

        ContextPool contextPool = createNiceMock(ContextPool.class);
        try {
            expect(contextPool.getOrThrow(ZxSpectrumBus.class)).andReturn(bus).anyTimes();
            expect(contextPool.getOrThrow(DeviceContext.class)).andReturn(earLine).anyTimes();
        } catch (PluginInitializationException e) {
            throw new AssertionError(e);
        }
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(contextPool).anyTimes();
        expect(applicationApi.getRunMode()).andReturn(runMode).anyTimes();
        PluginSettings settings = createMock(PluginSettings.class);
        expect(settings.getPath(anyString())).andAnswer(() -> find(values)).anyTimes();
        expect(settings.getList(anyString(), eq(String.class))).andAnswer(() -> find(values)).anyTimes();
        replay(bus, earLine, contextPool, applicationApi, settings);
        return new DeviceImpl(1, applicationApi, settings);
    }

    @SuppressWarnings("unchecked")
    private static <T> Optional<T> find(Map<String, Object> values) {
        return Optional.ofNullable((T) values.get((String) getCurrentArgument(0)));
    }
}
