/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.Console;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.RunStateListener;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import org.easymock.Capture;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static net.emustudio.plugins.device.vt100.DeviceImpl.DATA_ADDRESS;
import static net.emustudio.plugins.device.vt100.DeviceImpl.STATUS_ADDRESS;
import static net.emustudio.plugins.device.vt100.Input.STATUS_ENDED;
import static net.emustudio.plugins.device.vt100.Input.STATUS_READY;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Capture<DeviceContext<Byte>> port;
    private Capture<RunStateListener> runStateListener;
    private ContextPool pool;
    private MachineControl control;

    @Before
    public void setUp() {
        port = newCapture();
        pool = createMock(ContextPool.class);
        pool.register(eq(DeviceContext.class), capture(port));
        expectLastCall().once();
        replay(pool);

        runStateListener = newCapture();
        control = createNiceMock(MachineControl.class);
        control.addRunStateListener(capture(runStateListener));
        expectLastCall().once();
        replay(control);
    }

    private ApplicationApi createApi(RunMode runMode, Console console, GUI gui) {
        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        expect(api.getRunMode()).andReturn(runMode).anyTimes();
        expect(api.getMachineControl()).andReturn(control).anyTimes();
        if (console != null) {
            expect(api.getConsole()).andReturn(console).anyTimes();
        }
        if (gui != null) {
            expect(api.getGUI()).andReturn(gui).anyTimes();
        }
        replay(api);
        return api;
    }

    private static PluginSettings createSettings(String inputFile, String outputFile, int columns, int rows) {
        PluginSettings settings = createMock(PluginSettings.class);
        expect(settings.getPath(DeviceImpl.INPUT_FILE)).andReturn(Optional.of(Path.of(inputFile))).anyTimes();
        expect(settings.getPath(DeviceImpl.OUTPUT_FILE)).andReturn(Optional.of(Path.of(outputFile))).anyTimes();
        expect(settings.getInt(DeviceImpl.COLUMNS)).andReturn(Optional.of(columns)).anyTimes();
        expect(settings.getInt(DeviceImpl.ROWS)).andReturn(Optional.of(rows)).anyTimes();
        replay(settings);
        return settings;
    }

    private DeviceImpl createDevice(RunMode runMode, Console console, GUI gui, String inputFile, String outputFile)
            throws PluginInitializationException {
        DeviceImpl device = new DeviceImpl(0L, createApi(runMode, console, gui), createSettings(inputFile, outputFile, 20, 5));
        device.initialize();
        return device;
    }

    private Path file(String content) throws IOException {
        Path file = folder.newFile().toPath();
        Files.writeString(file, content);
        return file;
    }

    private void print(String text) {
        for (char c : text.toCharArray()) {
            port.getValue().write(DATA_ADDRESS, (byte) c);
        }
    }

    private int status() {
        return port.getValue().read(STATUS_ADDRESS);
    }

    @Test
    public void testDescriptorIsFromTheBuild() {
        DeviceImpl device = new DeviceImpl(0L, createApi(RunMode.GUI, null, null), createMock(PluginSettings.class));
        assertFalse(device.getDescriptor().getVersion().contains("@"));
        assertEquals(Byte.class, port.getValue().getDataType());
        assertTrue(port.getValue().canRead());
        assertTrue(port.getValue().canWrite());
    }

    @Test
    public void testInputFileIsReadAndThenEnds() throws Exception {
        createDevice(RunMode.GUI, null, null, file("ab").toString(), "-");

        assertEquals(STATUS_READY, status());
        assertEquals('a', (byte) port.getValue().read(DATA_ADDRESS));
        assertEquals('b', (byte) port.getValue().read(DATA_ADDRESS));
        assertEquals(STATUS_ENDED, status());
        assertEquals(0, (byte) port.getValue().read(DATA_ADDRESS));
    }

    @Test
    public void testResetReadsInputFileAgain() throws Exception {
        DeviceImpl device = createDevice(RunMode.GUI, null, null, file("a").toString(), "-");
        port.getValue().read(DATA_ADDRESS);

        device.reset();

        assertEquals('a', (byte) port.getValue().read(DATA_ADDRESS));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testReadingUnknownAddressFails() throws Exception {
        createDevice(RunMode.GUI, null, null, "-", "-");
        port.getValue().read(2);
    }

    @Test
    public void testOutputFileGetsLinesAndRestWhenComputerStops() throws Exception {
        Path output = folder.getRoot().toPath().resolve("out.txt");
        DeviceImpl device = createDevice(RunMode.GUI, null, null, "-", output.toString());

        print("hi\nyo");
        assertEquals("hi\n", Files.readString(output));

        runStateListener.getValue().runStateChanged(CPU.RunState.STATE_RUNNING);
        assertEquals("hi\n", Files.readString(output));
        runStateListener.getValue().runStateChanged(CPU.RunState.STATE_STOPPED_NORMAL);
        assertEquals("hi\nyo", Files.readString(output));

        device.reset();
        assertEquals("", Files.readString(output));
        print("x");
        device.destroy();
        assertEquals("x", Files.readString(output));
    }

    @Test
    public void testOutputIsFlushedWhenProgramWaitsForInput() throws Exception {
        Path output = folder.getRoot().toPath().resolve("out.txt");
        createDevice(RunMode.GUI, null, null, "-", output.toString());

        print("name? ");
        assertEquals(0, status());

        assertEquals("name? ", Files.readString(output));
    }

    @Test
    public void testDashInAutomationMeansConsole() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Console console = createMock(Console.class);
        expect(console.in()).andReturn(new ByteArrayInputStream("ok".getBytes(StandardCharsets.US_ASCII))).once();
        expect(console.out()).andReturn(out).once();
        replay(console);
        DeviceImpl device = createDevice(RunMode.CLI_AUTO, console, null, "-", "-");

        long deadline = System.currentTimeMillis() + 5000;
        while (status() != STATUS_READY && System.currentTimeMillis() < deadline) {
            Thread.sleep(1);
        }
        assertEquals('o', (byte) port.getValue().read(DATA_ADDRESS));
        while (status() == 0 && System.currentTimeMillis() < deadline) {
            Thread.sleep(1);
        }
        assertEquals('k', (byte) port.getValue().read(DATA_ADDRESS));
        while (status() != STATUS_ENDED && System.currentTimeMillis() < deadline) {
            Thread.sleep(1);
        }
        assertEquals(STATUS_ENDED, status());

        print("a\nb");
        assertEquals("a\n", out.toString(StandardCharsets.US_ASCII));
        device.destroy();
        assertEquals("a\nb", out.toString(StandardCharsets.US_ASCII));
        verify(console);
    }

    @Test
    public void testDashWithoutAutomationMeansKeyboardAndScreenOnly() throws Exception {
        DeviceImpl device = createDevice(RunMode.GUI, null, null, "-", "-");

        print("hello\n");

        assertEquals(0, status());
        device.reset();
        device.destroy();
    }

    @Test
    public void testWindowShowsScreenAndTypedKeys() throws Exception {
        ScreenStub screen = new ScreenStub(20, 5);
        LampStub lamp = new LampStub();
        Capture<Runnable> clear = newCapture();
        Button button = createNiceMock(Button.class);
        expect(button.tooltip(anyString())).andReturn(button).anyTimes();
        replay(button);
        Toolbar toolbar = createMock(Toolbar.class);
        expect(toolbar.button(eq("Clear screen"), capture(clear))).andReturn(button).once();
        replay(toolbar);
        Panel row = createMock(Panel.class);
        expect(row.lamp("Waiting for input")).andReturn(lamp).once();
        replay(row);
        Window window = createMock(Window.class);
        expect(window.toolbar()).andReturn(toolbar).once();
        expect(window.textScreen(20, 5)).andReturn(screen).once();
        expect(window.onKey(anyObject())).andReturn(window).once();
        expect(window.row()).andReturn(row).once();
        window.show();
        expectLastCall().times(2);
        replay(window);
        GUI gui = createMock(GUI.class);
        expect(gui.window("VT100 terminal")).andReturn(window).once();
        replay(gui);
        DeviceImpl device = createDevice(RunMode.GUI, null, gui, "-", "-");
        print("before");

        device.showGUI();
        device.showGUI();
        print("\nafter");

        verify(window, gui, toolbar, row);
        assertEquals("before", screen.line(0));
        assertEquals("after", screen.line(1));

        assertEquals(0, status());
        assertTrue(lamp.on);
        assertTrue(screen.keyListener.keyChanged(new KeyEvent(Key.of('x'), 'x', true)));
        assertFalse(lamp.on);
        assertEquals(STATUS_READY, status());
        assertEquals('x', (byte) port.getValue().read(DATA_ADDRESS));

        clear.getValue().run();
        assertEquals("", screen.line(0));
    }

    @Test
    public void testResetClearsScreen() throws Exception {
        ScreenStub screen = new ScreenStub(20, 5);
        Window window = createNiceMock(Window.class);
        Toolbar toolbar = createNiceMock(Toolbar.class);
        Button button = createNiceMock(Button.class);
        Panel row = createNiceMock(Panel.class);
        expect(window.toolbar()).andReturn(toolbar);
        expect(toolbar.button(anyString(), anyObject())).andReturn(button);
        expect(button.tooltip(anyString())).andReturn(button);
        expect(window.textScreen(20, 5)).andReturn(screen);
        expect(window.row()).andReturn(row);
        expect(row.lamp(anyString())).andReturn(new LampStub());
        replay(window, toolbar, button, row);
        GUI gui = createMock(GUI.class);
        expect(gui.window(anyString())).andReturn(window);
        replay(gui);
        DeviceImpl device = createDevice(RunMode.GUI, null, gui, "-", "-");
        device.showGUI();
        print("text");

        device.reset();

        assertEquals("", screen.line(0));
        assertEquals(0, screen.cursorColumn);
    }

    @Test(expected = PluginInitializationException.class)
    public void testEmptyScreenIsRejected() throws Exception {
        new DeviceImpl(0L, createApi(RunMode.GUI, null, null), createSettings("-", "-", 0, 24)).initialize();
    }

    private static final class LampStub implements Lamp {
        boolean on;

        @Override
        public Lamp on(boolean on) {
            this.on = on;
            return this;
        }

        @Override
        public boolean isOn() {
            return on;
        }

        @Override
        public Lamp grow() {
            return this;
        }

        @Override
        public Lamp style(Style... styles) {
            return this;
        }

        @Override
        public Lamp tooltip(String text) {
            return this;
        }

        @Override
        public Lamp enabled(boolean enabled) {
            return this;
        }

        @Override
        public Lamp visible(boolean visible) {
            return this;
        }

        @Override
        public void focus() {
        }
    }
}
