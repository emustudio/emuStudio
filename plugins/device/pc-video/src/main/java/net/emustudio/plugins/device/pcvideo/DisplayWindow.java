/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.ui.Area;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Image;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

import java.net.URL;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Window with the screen, which passes keys to the keyboard. It shows either the original monitor with working knobs and
 * a toolbar below it, or only the screen with a toolbar above it.
 */
final class DisplayWindow {
    private static final int REFRESH_MILLIS = 33;
    private static final int FLICKER_REFRESH_MILLIS = 5; // shorter than a frame, for which it waits
    private static final int PAUSED_REFRESH_MILLIS = 100;
    private static final int CENTER = 50;
    private static final int KNOB_RADIUS = 24;

    private final PcVideo video;
    private final XtKeyboardContext keyboard; // null if there is none
    private final KeyboardView keyboardView; // null if there is no keyboard
    private final Window window;
    private final PixelScreen screen;
    private final int[] pixels;
    private final int[] levels = new int[256];
    private volatile int contrast = CENTER;
    private volatile int brightness = CENTER;
    private volatile boolean powered = true;
    private ScheduledExecutorService refreshing; // null if the window is closed

    DisplayWindow(String title, GUI gui, PcVideo video, XtKeyboardContext keyboard, boolean artwork) {
        this.video = Objects.requireNonNull(video);
        this.keyboard = keyboard;
        this.pixels = new int[video.width() * video.height()];
        this.window = gui.window(title);

        Toolbar toolbar = artwork ? null : window.toolbar();
        this.screen = artwork
                ? addMonitor() : window.pixelScreen(video.width(), video.height()).grow();
        if (keyboard == null) {
            keyboardView = null;
        } else {
            if (artwork) {
                addKeyboardToggle(window.toolbar());
                keyboardView = new KeyboardPicture(window, keyboard, monitorWidth());
            } else {
                addKeyboardToggle(toolbar);
                keyboardView = new KeyboardButtons(window.row(), keyboard, screen::focus);
            }
            screen.onKey(this::keyChanged).onFocus(this::focusChanged);
            window.onKey(this::keyChanged).onFocus(this::focusChanged);
        }
        if (!artwork) {
            toolbar.slider("Contrast", 0, 100).icon(resource("contrast.svg")).value(CENTER).tooltip("Contrast")
                    .onChange(value -> contrast = value);
            toolbar.slider("Brightness", 0, 100).icon(resource("brightness.svg")).value(CENTER).tooltip("Brightness")
                    .onChange(value -> brightness = value);
        }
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

    private void addKeyboardToggle(Toolbar toolbar) {
        toolbar.toggle("Keyboard").icon(resource("keyboard.svg")).tooltip("Show the keyboard of the IBM PC/XT")
                .onChange(this::showKeyboard);
    }

    private PixelScreen addMonitor() {
        boolean monochrome = video.isMonochrome();
        Image monitor = window.image(resource(monochrome ? "ibm-5151-monitor.png" : "ibm-5153-monitor.png")).grow();
        if (monochrome) {
            addLevels(monitor, 1267, 639, 756);
        } else {
            Lamp lamp = monitor.lamp(Area.circle(1306, 498, 10), "Power").on(true);
            monitor.toggle(Area.circle(1310, 579, KNOB_RADIUS), "Power").on(true).onChange(on -> {
                powered = on;
                lamp.on(on);
            });
            addLevels(monitor, 1310, 686, 796);
        }
        Area area = monochrome ? Area.rectangle(202, 178, 864, 648) : Area.rectangle(198, 148, 912, 684);
        return monitor.pixelScreen(area, video.width(), video.height());
    }

    /**
     * @return width of the monitor when the pixels have their original size
     */
    private int monitorWidth() {
        double scale = video.isMonochrome() ? 1462.0 / 864 : 1469.0 / 912; // picture to its screen
        return (int) Math.ceil(scale * video.width());
    }

    private void addLevels(Image monitor, int x, int contrastY, int brightnessY) {
        monitor.slider(Area.circle(x, contrastY, KNOB_RADIUS), "Contrast (drag or scroll)", 0, 100).value(CENTER)
                .onChange(value -> contrast = value);
        monitor.slider(Area.circle(x, brightnessY, KNOB_RADIUS), "Brightness (drag or scroll)", 0, 100).value(CENTER)
                .onChange(value -> brightness = value);
    }

    private void showKeyboard(boolean visible) {
        if (!visible) {
            releaseKeys();
        }
        keyboardView.visible(visible);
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
        keyboardView.clearModifiers();
        keyboardView.showHostKeys(keyboard.getHostKeys());
    }

    private void refresh() {
        try {
            video.awaitFrame(PAUSED_REFRESH_MILLIS);
        } catch (InterruptedException e) {
            return; // the window was closed
        }
        if (powered) {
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
        keyboardView.showHostKeys(keyboard.getHostKeys());
        return used;
    }

    private void focusChanged(boolean focused) {
        if (!focused) {
            keyboard.focusLost();
            keyboardView.showHostKeys(keyboard.getHostKeys());
        }
    }
}
