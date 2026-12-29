/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.ui.Area;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Image;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Slider;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

import java.net.URL;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Window with the screen, which passes keys to the keyboard. It shows either pictures of the original monitor with working
 * knobs and of the keyboard, or only the screen and buttons. The user switches it in the toolbar.
 */
final class DisplayWindow {
    private static final int REFRESH_MILLIS = 33;
    private static final int FLICKER_REFRESH_MILLIS = 5; // shorter than a frame, for which it waits
    private static final int PAUSED_REFRESH_MILLIS = 100;
    private static final int CENTER = 50;
    private static final int KNOB_RADIUS = 24;

    private final PcVideo video;
    private final XtKeyboardContext keyboard; // null if there is none
    private final KeyboardView keyboardPicture; // null if there is no keyboard
    private final KeyboardView keyboardButtons; // shown instead of the picture; null if there is no keyboard
    private final Window window;
    private final URL monitorPicture;
    private final Image monitor;
    private final PixelScreen screen;
    private final Slider contrastSlider; // shown instead of the knobs
    private final Slider brightnessSlider;
    private final int[] pixels;
    private final int[] levels = new int[256];
    private volatile int contrast = CENTER;
    private volatile int brightness = CENTER;
    private volatile boolean powered = true;
    private volatile boolean noArtwork;
    private boolean keyboardShown; // UI thread only
    private ScheduledExecutorService refreshing; // null if the window is closed

    /**
     * @param noArtwork       true if pictures are hidden at first
     * @param noArtworkChange called when the user hides or shows the pictures
     */
    DisplayWindow(String title, GUI gui, PcVideo video, XtKeyboardContext keyboard, boolean noArtwork,
                  Consumer<Boolean> noArtworkChange) {
        this.video = Objects.requireNonNull(video);
        this.keyboard = keyboard;
        this.noArtwork = noArtwork;
        this.pixels = new int[video.width() * video.height()];
        this.window = gui.window(title);
        this.monitorPicture = resource(video.isMonochrome() ? "ibm-5151-monitor.png" : "ibm-5153-monitor.png");
        this.monitor = window.image(monitorPicture).grow();
        this.screen = addScreen();

        Toolbar toolbar = window.toolbar();
        if (keyboard != null) {
            toolbar.toggle("Keyboard").icon(resource("keyboard.svg")).tooltip("Show the keyboard of the IBM PC/XT")
                    .onChange(this::showKeyboard);
        }
        toolbar.toggle("No artwork").icon(resource("no-artwork.svg")).on(noArtwork)
                .tooltip("Shows only the screen, without pictures of the monitor and the keyboard")
                .onChange(on -> {
                    setNoArtwork(on);
                    noArtworkChange.accept(on);
                });
        this.contrastSlider = toolbar.slider("Contrast", 0, 100).icon(resource("contrast.svg")).tooltip("Contrast");
        this.brightnessSlider = toolbar.slider("Brightness", 0, 100).icon(resource("brightness.svg"))
                .tooltip("Brightness");
        addMonitorControls();

        if (keyboard == null) {
            keyboardPicture = null;
            keyboardButtons = null;
        } else {
            keyboardPicture = new KeyboardPicture(window, keyboard, monitorWidth());
            keyboardButtons = new KeyboardButtons(window.row(), keyboard, screen::focus);
            screen.onKey(this::keyChanged).onFocus(this::focusChanged);
            window.onKey(this::keyChanged).onFocus(this::focusChanged);
        }
        showMonitor();
        window.onClose(this::closed);
    }

    void show() {
        if (refreshing == null) {
            refreshing = Executors.newSingleThreadScheduledExecutor(action -> {
                Thread thread = new Thread(action, "pc-video-screen");
                thread.setDaemon(true);
                return thread;
            });
            refreshing.scheduleWithFixedDelay(this::refresh, 0,
                    video.isFlickering() ? FLICKER_REFRESH_MILLIS : REFRESH_MILLIS, TimeUnit.MILLISECONDS);
        }
        window.show();
        screen.focus();
    }

    private static URL resource(String name) {
        return DisplayWindow.class.getResource(name);
    }

    private PixelScreen addScreen() {
        Area area = video.isMonochrome()
                ? Area.rectangle(202, 178, 864, 648) : Area.rectangle(198, 148, 912, 684);
        return monitor.pixelScreen(area, video.width(), video.height());
    }

    private void addMonitorControls() {
        if (video.isMonochrome()) {
            addLevels(1267, 639, 756);
        } else {
            Lamp lamp = monitor.lamp(Area.circle(1306, 498, 10), "Power").on(true);
            monitor.toggle(Area.circle(1310, 579, KNOB_RADIUS), "Power").on(true).onChange(on -> {
                powered = on;
                lamp.on(on);
            });
            addLevels(1310, 686, 796);
        }
    }

    /**
     * @return width of the monitor when the pixels have their original size
     */
    private int monitorWidth() {
        double scale = video.isMonochrome() ? 1462.0 / 864 : 1469.0 / 912; // picture to its screen
        return (int) Math.ceil(scale * video.width());
    }

    private void addLevels(int x, int contrastY, int brightnessY) {
        Slider contrastKnob = monitor.slider(
                Area.circle(x, contrastY, KNOB_RADIUS), "Contrast (drag or scroll)", 0, 100);
        Slider brightnessKnob = monitor.slider(
                Area.circle(x, brightnessY, KNOB_RADIUS), "Brightness (drag or scroll)", 0, 100);
        connect(contrastKnob, contrastSlider, value -> contrast = value);
        connect(brightnessKnob, brightnessSlider, value -> brightness = value);
    }

    /**
     * Lets a knob of the monitor and a slider in the toolbar change the same level.
     */
    private static void connect(Slider knob, Slider slider, IntConsumer level) {
        knob.value(CENTER).onChange(value -> {
            slider.value(value);
            level.accept(value);
        });
        slider.value(CENTER).onChange(value -> {
            knob.value(value);
            level.accept(value);
        });
    }

    private void setNoArtwork(boolean on) {
        if (keyboard != null) {
            releaseKeys(); // the other keyboard does not know about them
            // Hidden before the monitor changes, because each change also changes the size of the window
            shownKeyboard().visible(false);
        }
        noArtwork = on;
        showMonitor();
        if (keyboard != null) {
            shownKeyboard().visible(keyboardShown);
        }
        screen.focus();
    }

    private void showMonitor() {
        if (noArtwork) {
            monitor.noImage();
        } else {
            monitor.image(monitorPicture);
        }
        contrastSlider.visible(noArtwork);
        brightnessSlider.visible(noArtwork);
    }

    private KeyboardView shownKeyboard() {
        return noArtwork ? keyboardButtons : keyboardPicture;
    }

    private void showKeyboard(boolean visible) {
        if (!visible) {
            releaseKeys();
        }
        keyboardShown = visible;
        shownKeyboard().visible(visible);
        screen.focus();
    }

    private void closed() {
        refreshing.shutdownNow();
        refreshing = null;
        if (keyboard != null) {
            releaseKeys();
        }
    }

    private void releaseKeys() {
        keyboard.releaseKeys();
        keyboardPicture.clearModifiers();
        keyboardButtons.clearModifiers();
        showHostKeys();
    }

    private void showHostKeys() {
        Set<Integer> scanCodes = keyboard.getHostKeys();
        keyboardPicture.showHostKeys(scanCodes);
        keyboardButtons.showHostKeys(scanCodes);
    }

    private void refresh() {
        try {
            video.awaitFrame(PAUSED_REFRESH_MILLIS);
        } catch (InterruptedException e) {
            return; // the window was closed
        }
        if (powered || noArtwork) { // the power knob is only in the picture
            video.draw(pixels);
            adjustLevels();
        } else {
            Arrays.fill(pixels, 0);
        }
        screen.draw(pixels);
    }

    private void adjustLevels() {
        int gain = contrast;
        int offset = brightness;
        if (gain == CENTER && offset == CENTER) {
            return;
        }
        for (int i = 0; i < levels.length; i++) {
            levels[i] = Math.max(0, Math.min(255, i * gain / CENTER + 128 * (offset - CENTER) / 100));
        }
        for (int i = 0; i < pixels.length; i++) {
            int color = pixels[i];
            pixels[i] = levels[color >>> 16] << 16 | levels[(color >>> 8) & 0xFF] << 8 | levels[color & 0xFF];
        }
    }

    private boolean keyChanged(KeyEvent event) {
        boolean used = keyboard.keyChanged(event);
        showHostKeys();
        return used;
    }

    private void focusChanged(boolean focused) {
        if (!focused) {
            keyboard.focusLost();
            showHostKeys();
        }
    }
}
