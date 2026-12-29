/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.adm3a;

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
import net.emustudio.emulib.plugin.device.DeviceContext.ReadState;
import net.emustudio.emulib.ui.Area;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Image;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Toggle;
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
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;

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

    private static PluginSettings createSettings(String inputFile, String outputFile, boolean halfDuplex) {
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getPath(DeviceImpl.INPUT_FILE)).andReturn(Optional.of(Path.of(inputFile))).anyTimes();
        expect(settings.getPath(DeviceImpl.OUTPUT_FILE)).andReturn(Optional.of(Path.of(outputFile))).anyTimes();
        expect(settings.getBoolean(DeviceImpl.HALF_DUPLEX)).andReturn(Optional.of(halfDuplex)).anyTimes();
        expect(settings.getString(DeviceImpl.FONT)).andReturn(Optional.of("modern")).anyTimes();
        replay(settings);
        return settings;
    }

    private DeviceImpl createDevice(RunMode runMode, Console console, GUI gui, String inputFile, String outputFile)
            throws PluginInitializationException {
        DeviceImpl device = new DeviceImpl(0L, createApi(runMode, console, gui), createSettings(inputFile, outputFile, false));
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
            port.getValue().write(0, (byte) c);
        }
    }

    private ReadState status() {
        return port.getValue().getReadState(0);
    }

    private ReadState waitForStatus() {
        for (int i = 0; i < Input.DEFAULT_POLLS_BEFORE_TYPING - 1; i++) {
            assertEquals(ReadState.WAITING, status());
        }
        return status();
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
    public void testInputFileIsTypedWhenProgramWaits() throws Exception {
        createDevice(RunMode.GUI, null, null, file("ab").toString(), "-");

        assertEquals(ReadState.READY, waitForStatus());
        assertEquals('a', (byte) port.getValue().read(0));
        assertEquals(ReadState.READY, waitForStatus());
        assertEquals('b', (byte) port.getValue().read(0));
        assertEquals(ReadState.ENDED, status());
        assertEquals(0, (byte) port.getValue().read(0));
    }

    @Test
    public void testPrintingDelaysInputFile() throws Exception {
        createDevice(RunMode.GUI, null, null, file("a").toString(), "-");

        assertEquals(ReadState.WAITING, status());
        print("x");
        assertEquals(ReadState.READY, waitForStatus());
    }

    @Test
    public void testResetReadsInputFileAgain() throws Exception {
        DeviceImpl device = createDevice(RunMode.GUI, null, null, file("a").toString(), "-");
        waitForStatus();
        port.getValue().read(0);

        device.reset();

        assertEquals(ReadState.READY, waitForStatus());
        assertEquals('a', (byte) port.getValue().read(0));
    }

    @Test
    public void testOutputFileGetsLinesAndRestWhenComputerStops() throws Exception {
        Path output = folder.getRoot().toPath().resolve("out.txt");
        DeviceImpl device = createDevice(RunMode.GUI, null, null, "-", output.toString());

        print("hi\r\nyo");
        assertEquals("hi\r\n", Files.readString(output));

        runStateListener.getValue().runStateChanged(CPU.RunState.STATE_STOPPED_NORMAL);
        assertEquals("hi\r\nyo", Files.readString(output));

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

        print("A>");
        assertEquals(ReadState.WAITING, status());

        assertEquals("A>", Files.readString(output));
    }

    @Test
    public void testDashInAutomationMeansConsole() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Console console = createMock(Console.class);
        expect(console.in()).andReturn(new ByteArrayInputStream("o".getBytes(StandardCharsets.US_ASCII))).once();
        expect(console.out()).andReturn(out).once();
        replay(console);
        DeviceImpl device = createDevice(RunMode.CLI_AUTO, console, null, "-", "-");

        long deadline = System.currentTimeMillis() + 5000;
        while (status() != ReadState.READY && System.currentTimeMillis() < deadline) {
            Thread.sleep(1);
        }
        assertEquals('o', (byte) port.getValue().read(0));
        while (status() != ReadState.ENDED && System.currentTimeMillis() < deadline) {
            Thread.sleep(1);
        }
        assertEquals(ReadState.ENDED, status());

        print("a\nb");
        assertEquals("a\n", out.toString(StandardCharsets.US_ASCII));
        device.destroy();
        assertEquals("a\nb", out.toString(StandardCharsets.US_ASCII));
        verify(console);
    }

    @Test
    public void testDashWithoutAutomationMeansKeyboardAndScreenOnly() throws Exception {
        DeviceImpl device = createDevice(RunMode.GUI, null, null, "-", "-");

        print("hello\r\n");

        assertEquals(ReadState.WAITING, status());
        device.reset();
        device.destroy();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testWindowShowsScreenAndTypedKeys() throws Exception {
        ScreenStub screen = new ScreenStub(Display.COLUMNS, Display.ROWS);
        Lamp lamp = createNiceMock(Lamp.class);
        expect(lamp.tooltip(anyString())).andReturn(lamp).anyTimes();
        replay(lamp);
        Capture<Runnable> clear = newCapture();
        Button button = createNiceMock(Button.class);
        expect(button.icon(anyObject())).andReturn(button).anyTimes();
        expect(button.tooltip(anyString())).andReturn(button).anyTimes();
        replay(button);
        Capture<Consumer<Boolean>> halfDuplex = newCapture();
        Toggle toggle = createNiceMock(Toggle.class);
        expect(toggle.on(false)).andReturn(toggle).once();
        expect(toggle.icon(isA(URL.class))).andReturn(toggle).once();
        expect(toggle.tooltip(anyString())).andReturn(toggle).anyTimes();
        expect(toggle.onChange(capture(halfDuplex))).andReturn(toggle).once();
        replay(toggle);
        Capture<Consumer<Boolean>> noArtwork = newCapture();
        Toggle artworkToggle = createNiceMock(Toggle.class);
        expect(artworkToggle.on(true)).andReturn(artworkToggle).once();
        expect(artworkToggle.icon(isA(URL.class))).andReturn(artworkToggle).once();
        expect(artworkToggle.tooltip(anyString())).andReturn(artworkToggle).anyTimes();
        expect(artworkToggle.onChange(capture(noArtwork))).andReturn(artworkToggle).once();
        replay(artworkToggle);
        Choice<DeviceImpl.Font> choice = createNiceMock(Choice.class);
        expect(choice.icon(isA(URL.class))).andReturn(choice).once();
        expect(choice.format(anyObject())).andReturn(choice).anyTimes();
        expect(choice.select(DeviceImpl.Font.MODERN)).andReturn(choice).once();
        expect(choice.onChange(anyObject())).andReturn(choice).anyTimes();
        replay(choice);
        Toolbar toolbar = createNiceMock(Toolbar.class);
        expect(toolbar.grow()).andReturn(toolbar).anyTimes();
        expect(toolbar.button(eq("Clear screen"), capture(clear))).andReturn(button).once();
        expect(toolbar.toggle("Half duplex")).andReturn(toggle).once();
        expect(toolbar.toggle("No artwork")).andReturn(artworkToggle).once();
        expect(toolbar.<DeviceImpl.Font>choice(eq("Font"), anyObject())).andReturn(choice).once();
        replay(toolbar);
        Panel row = createMock(Panel.class);
        expect(row.lamp("Waiting for input")).andReturn(lamp).once();
        expect(row.toolbar()).andReturn(toolbar).once();
        replay(row);
        Image picture = createStrictMock(Image.class);
        expect(picture.grow()).andReturn(picture).once();
        expect(picture.noImage()).andReturn(picture).once();
        expect(picture.textScreen(anyObject(Area.class), eq(Display.COLUMNS), eq(Display.ROWS))).andReturn(screen).once();
        expect(picture.image(isA(URL.class))).andReturn(picture).once();
        expect(picture.noImage()).andReturn(picture).once();
        replay(picture);
        Window window = createMock(Window.class);
        expect(window.image(isA(URL.class))).andReturn(picture).once();
        expect(window.onKey(anyObject())).andReturn(window).once();
        expect(window.row()).andReturn(row).once();
        window.show();
        expectLastCall().times(2);
        replay(window);
        GUI gui = createMock(GUI.class);
        expect(gui.window("LSI ADM-3A terminal")).andReturn(window).once();
        replay(gui);
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getPath(anyString())).andReturn(Optional.of(Path.of("-"))).anyTimes();
        expect(settings.getBoolean(DeviceImpl.HALF_DUPLEX)).andReturn(Optional.of(false)).anyTimes();
        expect(settings.getBoolean(DeviceImpl.NO_ARTWORK)).andReturn(Optional.of(true)).anyTimes();
        expect(settings.getString(DeviceImpl.FONT)).andReturn(Optional.of("modern")).anyTimes();
        settings.set(DeviceImpl.NO_ARTWORK, false);
        expectLastCall().once();
        settings.set(DeviceImpl.NO_ARTWORK, true);
        expectLastCall().once();
        replay(settings);
        DeviceImpl device = new DeviceImpl(0L, createApi(RunMode.GUI, null, gui), settings);
        device.initialize();
        print("before");

        device.showGUI();
        device.showGUI();
        print("\r\nafter");

        verify(window, gui, toolbar, row, toggle, artworkToggle, choice);
        assertEquals("before", screen.line(0));
        assertEquals("after", screen.line(1));

        assertTrue(screen.keyListener.keyChanged(new KeyEvent(Key.of(Key.Code.ENTER), '\n', true)));
        assertEquals(ReadState.READY, status());
        assertEquals(0x0D, (byte) port.getValue().read(0));
        assertEquals("after", screen.line(1));

        halfDuplex.getValue().accept(true);
        assertTrue(screen.keyListener.keyChanged(new KeyEvent(Key.of('x'), 'x', true)));
        assertEquals("afterx", screen.line(1));
        assertEquals('x', (byte) port.getValue().read(0));

        noArtwork.getValue().accept(false);
        noArtwork.getValue().accept(true);
        verify(picture);
        assertEquals("afterx", screen.line(1));
        verify(settings);

        clear.getValue().run();
        assertEquals("", screen.line(0));
    }
}
