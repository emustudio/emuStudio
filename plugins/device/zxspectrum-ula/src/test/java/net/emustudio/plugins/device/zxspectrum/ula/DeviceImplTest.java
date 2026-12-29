/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Slider;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import org.easymock.Capture;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import static net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile.attributeAddress;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    private static final long TIMEOUT_MILLIS = 5000;
    private static final int BORDER = 16;
    private static final ModelProfile MODEL = ModelProfile.PENTAGON_128K;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final BusStub bus = new BusStub(MODEL);
    private final Map<String, Consumer<Object>> onChange = new HashMap<>();
    private final Map<String, Boolean> on = new HashMap<>();
    private PixelScreenStub pixelScreen;
    private Capture<Runnable> windowClosed;
    private Integer savedTransparency; // null if it was not saved
    private Path audioFile;
    private Path screenFile;
    private Path videoFile;
    private DeviceImpl device;

    @Before
    public void setUp() {
        audioFile = folder.getRoot().toPath().resolve("sound.wav");
        screenFile = folder.getRoot().toPath().resolve("picture.scr");
        videoFile = folder.getRoot().toPath().resolve("video.mp4");
    }

    @After
    public void tearDown() {
        if (device != null) {
            device.destroy();
        }
    }

    private PluginSettings createSettings(int borderSize) {
        return createSettings(borderSize, KeyboardOverlay.MAX_TRANSPARENCY);
    }

    private PluginSettings createSettings(int borderSize, int transparency) {
        PluginSettings settings = createMock(PluginSettings.class);
        expect(settings.getInt(DeviceImpl.BORDER_SIZE)).andReturn(Optional.of(borderSize)).anyTimes();
        expect(settings.getInt(DeviceImpl.KEYBOARD_TRANSPARENCY)).andReturn(Optional.of(transparency)).anyTimes();
        settings.set(DeviceImpl.KEYBOARD_TRANSPARENCY, 80);
        expectLastCall().andAnswer(() -> savedTransparency = 80).anyTimes();
        expect(settings.getPath(DeviceImpl.AUDIO_FILE)).andReturn(Optional.of(audioFile)).anyTimes();
        expect(settings.getPath(DeviceImpl.SCREEN_FILE)).andReturn(Optional.of(screenFile)).anyTimes();
        replay(settings);
        return settings;
    }

    private ApplicationApi createApi(RunMode runMode) throws Exception {
        ContextPool pool = createMock(ContextPool.class);
        expect(pool.getOrThrow(ZxSpectrumBus.class)).andReturn(bus).anyTimes();
        Dialogs dialogs = createMock(Dialogs.class);
        expect(dialogs.saveFile(anyString(), isNull(), anyObject())).andReturn(Optional.of(videoFile)).anyTimes();
        replay(pool, dialogs);

        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        expect(api.getRunMode()).andReturn(runMode).anyTimes();
        expect(api.getDialogs()).andReturn(dialogs).anyTimes();
        if (runMode.isGui()) {
            expect(api.getGUI()).andReturn(createGui()).anyTimes();
        }
        replay(api);
        return api;
    }

    @SuppressWarnings("unchecked")
    private GUI createGui() {
        Toolbar toolbar = createNiceMock(Toolbar.class);
        expect(toolbar.toggle(anyString())).andAnswer(
                () -> widget(Toggle.class, (String) getCurrentArguments()[0])).anyTimes();
        expect(toolbar.choice(anyString(), anyObject())).andAnswer(
                () -> widget(Choice.class, (String) getCurrentArguments()[0])).anyTimes();
        expect(toolbar.slider(anyString(), eq(0), eq(100))).andAnswer(
                () -> widget(Slider.class, (String) getCurrentArguments()[0])).anyTimes();

        Panel keys = createNiceMock(Panel.class);
        expect(keys.gap(anyInt())).andReturn(keys).anyTimes();
        expect(keys.toggleButton(anyString())).andAnswer(
                () -> widget(Toggle.class, (String) getCurrentArguments()[0])).anyTimes();

        windowClosed = newCapture();
        Window window = createNiceMock(Window.class);
        int width = 256 + 2 * BORDER;
        int height = 192 + 2 * BORDER;
        expect(window.toolbar()).andReturn(toolbar).once();
        expect(window.tiles(10)).andReturn(keys).once();
        expect(window.pixelScreen(width, height)).andAnswer(() -> pixelScreen = new PixelScreenStub(width, height)).once();
        expect(window.onKey(anyObject(KeyListener.class))).andReturn(window).anyTimes();
        expect(window.onClose(capture(windowClosed))).andReturn(window).once();

        GUI gui = createMock(GUI.class);
        expect(gui.window(contains(MODEL.displayName))).andReturn(window).once();
        replay(toolbar, keys, window, gui);
        return gui;
    }

    /**
     * Creates a widget which returns itself from all setters and remembers its callback.
     */
    @SuppressWarnings("unchecked")
    private <T> T widget(Class<T> type, String name) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, arguments) -> {
            if (method.getName().equals("onChange")) {
                onChange.put(name, arguments[0] instanceof IntConsumer
                        ? value -> ((IntConsumer) arguments[0]).accept((Integer) value)
                        : (Consumer<Object>) arguments[0]);
            } else if (method.getName().equals("on")) {
                on.put(name, (Boolean) arguments[0]);
            }
            return proxy;
        });
    }

    private void createDevice(RunMode runMode) throws Exception {
        device = new DeviceImpl(0L, createApi(runMode), createSettings(BORDER));
        device.initialize();
    }

    private DeviceContext<Byte> port() {
        return bus.ports.get(Port.NUMBER);
    }

    private static void waitFor(BooleanSupplier condition) throws InterruptedException {
        long end = System.currentTimeMillis() + TIMEOUT_MILLIS;
        while (!condition.getAsBoolean()) {
            assertTrue("Timeout", System.currentTimeMillis() < end);
            Thread.sleep(5);
        }
    }

    @Test
    public void testDescriptorIsFromTheBuild() throws Exception {
        PluginDescriptor descriptor = new DeviceImpl(0L, createApi(RunMode.GUI), createSettings(BORDER)).getDescriptor();

        assertFalse(descriptor.getVersion().contains("@"));
        assertTrue(descriptor.getProvides().isEmpty());
        assertEquals(1, descriptor.getRequires().size());
    }

    @Test
    public void testWrongBorderFails() throws Exception {
        for (int borderSize : new int[]{-8, 20, 56}) {
            device = new DeviceImpl(0L, createApi(RunMode.GUI), createSettings(borderSize));
            assertThrows(PluginInitializationException.class, device::initialize);
        }
    }

    @Test
    public void testWrongTransparencyFails() throws Exception {
        for (int transparency : new int[]{-1, 101}) {
            device = new DeviceImpl(0L, createApi(RunMode.GUI), createSettings(BORDER, transparency));
            assertThrows(PluginInitializationException.class, device::initialize);
        }
    }

    @Test
    public void testInterruptLastsFromTheStartOfFrame() throws Exception {
        createDevice(RunMode.CLI_AUTO);

        bus.passCycles(MODEL.interruptTstates);
        bus.passCycles(MODEL.frameTstates - MODEL.interruptTstates - 1);
        assertEquals(0, bus.interrupts);

        bus.passCycles(MODEL.interruptTstates);
        assertEquals(1, bus.interrupts);
        assertEquals(0, bus.cancelledInterrupts);
        bus.passCycles(1);
        bus.passCycles(1);
        assertEquals(1, bus.interrupts);
        assertEquals("The CPU must not see the pulse after its end", 1, bus.cancelledInterrupts);
    }

    @Test
    public void testLateTimingDelaysThePicture() throws Exception {
        createDevice(RunMode.CLI_AUTO);
        bus.runState = CPU.RunState.STATE_RUNNING; // a stopped computer redraws the whole picture in the background
        int early = findDrawingCycle();
        bus.screenDelay = 1;
        assertEquals(early + 1, findDrawingCycle());
    }

    @Test
    public void testLateTimingHoldsTheInterruptOneCycleLonger() throws Exception {
        createDevice(RunMode.CLI_AUTO);
        bus.screenDelay = 1;
        bus.passCycles(MODEL.frameTstates - 1);

        bus.passCycles(MODEL.interruptTstates + 1);
        assertEquals(1, bus.interrupts);
        assertEquals(0, bus.cancelledInterrupts);
        bus.passCycles(1);
        assertEquals(1, bus.interrupts);
        assertEquals(1, bus.cancelledInterrupts);
    }

    private int findDrawingCycle() {
        PixelScreenStub pixels = new PixelScreenStub(256 + 2 * BORDER, 192 + 2 * BORDER);
        device.getScreen().attach(pixels);
        for (int cycle = MODEL.firstPixelTstate - 8; ; cycle++) {
            bus.write(attributeAddress(0, 0), 0);
            bus.passCycles(MODEL.frameTstates - bus.frameCycle + cycle);
            bus.write(attributeAddress(0, 0), 0b00_111_000);
            bus.passCycles(MODEL.lineTstates);
            device.getScreen().show();
            if (pixels.pixel(BORDER, BORDER) == 0) {
                return cycle;
            }
        }
    }

    @Test
    public void testEachFrameAdvancesFlash() throws Exception {
        createDevice(RunMode.CLI_AUTO);

        for (int i = 0; i < Screen.FLASH_FRAMES; i++) {
            assertFalse(device.getScreen().isFlashInverted());
            bus.passCycles(MODEL.frameTstates - 100);
            bus.passCycles(100);
        }

        assertTrue(device.getScreen().isFlashInverted());
    }

    @Test
    public void testCliModeHasNoWindowButDeviceWorks() throws Exception {
        createDevice(RunMode.CLI_AUTO);

        assertFalse(device.isGuiSupported());
        assertTrue(device.isAutomationSupported());
        device.showGUI();

        port().write(0x00FE, (byte) 0x11);
        assertEquals(1, device.getScreen().getBorder());
        assertEquals((byte) 0xFF, (byte) port().read(0x00FE));

        device.reset();
        assertEquals(Screen.RESET_BORDER, device.getScreen().getBorder());
        assertEquals((byte) 0xBF, (byte) port().read(0x00FE));
    }

    @Test
    public void testDestroyDetachesDeviceAndWritesFiles() throws Exception {
        createDevice(RunMode.CLI_AUTO);
        bus.write(attributeAddress(191, 31), 0x47);
        bus.passCycles(MODEL.frameTstates);

        device.destroy();

        assertTrue(bus.ports.isEmpty());
        assertTrue(bus.cyclesListeners.isEmpty());
        assertTrue(bus.cpuListeners.isEmpty());
        assertTrue(bus.memoryListeners.isEmpty());
        byte[] picture = Files.readAllBytes(screenFile);
        assertEquals(DeviceImpl.SCREEN_FILE_SIZE, picture.length);
        assertEquals(0x47, picture[picture.length - 1]);
        long samples = (Files.size(audioFile) - 44) / 4;
        assertEquals(MODEL.frameTstates * 48.0 / 3500, samples, 1);
    }

    @Test
    public void testDestroyWithoutInitializeDoesNothing() throws Exception {
        device = new DeviceImpl(0L, createApi(RunMode.GUI), createSettings(BORDER));
        device.destroy();

        assertFalse(Files.exists(screenFile));
    }

    @Test
    public void testWindowShowsPictureAndPassesKeys() throws Exception {
        bus.write(attributeAddress(0, 0), 0b00_010_000);
        createDevice(RunMode.GUI);

        device.showGUI();

        assertTrue(pixelScreen.focused);
        assertEquals(Screen.colour(Screen.RESET_BORDER, false), pixelScreen.pixel(0, 0));
        assertEquals(Screen.colour(2, false), pixelScreen.pixel(BORDER, BORDER));

        pixelScreen.keyListener.keyChanged(new KeyEvent(Key.of(Key.Code.A), 'a', true));
        pixelScreen.keyListener.keyChanged(new KeyEvent(Key.of(Key.Code.S), 's', true));
        assertEquals((byte) 0xBC, (byte) port().read(0xFDFE));
        pixelScreen.keyListener.focusLost();
        assertEquals((byte) 0xBF, (byte) port().read(0xFDFE));

        windowClosed.getValue().run();
        assertFalse(device.getScreen().isAttached());
        device.showGUI();
        assertTrue(device.getScreen().isAttached());
    }

    @Test
    public void testClickedAndHostKeysAreReadAndHighlighted() throws Exception {
        createDevice(RunMode.GUI);
        device.showGUI();
        String keyA = "A  STOP\nNEW";
        String keyS = "S  NOT\nSAVE";

        onChange.get(keyA).accept(true);
        pixelScreen.keyListener.keyChanged(new KeyEvent(Key.of(Key.Code.S), 's', true));
        assertEquals((byte) 0xBC, (byte) port().read(0xFDFE));
        assertTrue(on.get(keyA));
        assertTrue(on.get(keyS));

        for (int i = 0; i < Keyboard.CLICK_FRAMES; i++) {
            bus.passCycles(MODEL.frameTstates);
        }
        assertEquals((byte) 0xBD, (byte) port().read(0xFDFE));
        assertFalse(on.get(keyA));
        assertTrue(on.get(keyS));

        onChange.get("CAPS\nSHIFT").accept(true);
        assertEquals((byte) 0xBE, (byte) port().read(0xFEFE));
        windowClosed.getValue().run();
        assertEquals((byte) 0xBF, (byte) port().read(0xFEFE));
    }

    @Test
    public void testKeyboardOverlayFollowsShifts() throws Exception {
        createDevice(RunMode.GUI);
        device.showGUI();
        int[] picture = pixelScreen.pixels;

        onChange.get("Keyboard").accept(60);
        int[] labels = pixelScreen.pixels;
        assertEquals("The picture is enlarged", 3 * (256 + 2 * BORDER), pixelScreen.width);
        assertEquals(picture[0], pixelScreen.pixel(0, 0));
        assertNotEquals(picture[0], pixelScreen.pixel(pixelScreen.width / 2, pixelScreen.height - 20));

        Key shift = Key.of(Key.Code.SHIFT);
        pixelScreen.keyListener.keyChanged(new KeyEvent(shift, KeyEvent.NO_CHARACTER, true));
        int[] capsLabels = pixelScreen.pixels;
        assertFalse(Arrays.equals(labels, capsLabels));
        pixelScreen.keyListener.keyChanged(new KeyEvent(Key.of(Key.Code.CTRL), KeyEvent.NO_CHARACTER, true));
        assertFalse(Arrays.equals(labels, pixelScreen.pixels));
        assertFalse(Arrays.equals(capsLabels, pixelScreen.pixels));
        pixelScreen.keyListener.focusLost();
        assertArrayEquals(labels, pixelScreen.pixels);

        onChange.get("Keyboard").accept(0);
        assertArrayEquals(picture, pixelScreen.pixels);
    }

    @Test
    public void testKeyboardVisibleFromSettingsEnlargesPicture() throws Exception {
        device = new DeviceImpl(0L, createApi(RunMode.GUI), createSettings(BORDER, 40));
        device.initialize();

        device.showGUI();
        assertEquals(3 * (256 + 2 * BORDER), pixelScreen.width);
        pixelScreen.keyListener.focusLost();

        windowClosed.getValue().run();
        device.showGUI();
        assertEquals(3 * (256 + 2 * BORDER), pixelScreen.width);
    }

    @Test
    public void testOpacityChangesKeyboardAndIsSavedWhenWindowCloses() throws Exception {
        createDevice(RunMode.GUI);
        device.showGUI();

        onChange.get("Keyboard").accept(60);
        int[] keyboard = pixelScreen.pixels;
        onChange.get("Keyboard").accept(20);
        assertFalse(Arrays.equals(keyboard, pixelScreen.pixels));

        assertNull("Not saved while the slider moves", savedTransparency);
        windowClosed.getValue().run();
        assertEquals(80, (int) savedTransparency);
    }

    @Test
    public void testArrowsControlSelectedJoystick() throws Exception {
        createDevice(RunMode.GUI);
        device.showGUI();
        KeyEvent left = new KeyEvent(Key.of(Key.Code.LEFT), KeyEvent.NO_CHARACTER, true);

        pixelScreen.keyListener.keyChanged(left);
        assertEquals((byte) 0xAF, (byte) port().read(0xF7FE)); // CAPS SHIFT + 5

        onChange.get("").accept(1);
        assertEquals((byte) 0xBF, (byte) port().read(0xF7FE));
        pixelScreen.keyListener.keyChanged(left);
        assertEquals((byte) 0xBF, (byte) port().read(0xF7FE));
        assertEquals(2, (int) bus.joysticks.get(1));
    }

    @Test
    public void testFrameOfRunningComputerIsShown() throws Exception {
        createDevice(RunMode.GUI);
        device.showGUI();
        bus.runState = CPU.RunState.STATE_RUNNING;

        port().write(0x00FE, (byte) 4);
        bus.passCycles(MODEL.frameTstates);

        waitFor(() -> pixelScreen.pixel(0, 0) == Screen.colour(4, false));
    }

    @Test
    public void testChangeOfScreenMemoryRedrawsStoppedComputer() throws Exception {
        createDevice(RunMode.GUI);
        device.showGUI();

        bus.write(attributeAddress(0, 0), 0b00_001_000);

        waitFor(() -> pixelScreen.pixel(BORDER, BORDER) == Screen.colour(1, false));
    }

    @Test
    public void testRecordedVideoIsSaved() throws Exception {
        createDevice(RunMode.GUI);
        device.showGUI();

        onChange.get("Record").accept(true);
        for (int i = 0; i < 3; i++) {
            bus.passCycles(MODEL.frameTstates);
        }
        onChange.get("Record").accept(false);

        waitFor(() -> Files.exists(videoFile));
        assertTrue(Files.size(videoFile) > 0);
    }
}
