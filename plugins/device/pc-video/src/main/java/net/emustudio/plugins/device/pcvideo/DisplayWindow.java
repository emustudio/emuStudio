/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Window with the picture in the original monitor, which passes keys to the keyboard.
 */
final class DisplayWindow {
    private static final int REFRESH_MILLIS = 33;
    private static final int CENTER = 50;
    private static final int KNOB_RADIUS = 24;

    private final PcVideo video;
    private final XtKeyboardContext keyboard; // null if there is none
    private final KeyboardPanel keyboardPanel; // null if there is no keyboard
    private final Window window;
    private final PixelScreen screen;
    private final int[] pixels;
    private final int[] levels = new int[256];
    private volatile int contrast = CENTER;
    private volatile int brightness = CENTER;
    private volatile boolean powered = true;
    private ScheduledExecutorService refreshing; // null if the window is closed

    DisplayWindow(String title, GUI gui, PcVideo video, XtKeyboardContext keyboard) {
        this.video = Objects.requireNonNull(video);
        this.keyboard = keyboard;
        this.pixels = new int[video.width() * video.height()];
        this.window = gui.window(title);

        this.screen = window.pixelScreen(video.width(), video.height()).grow();
        if (video.isMonochrome()) {
            screen.background(DisplayWindow.class.getResource("ibm-5151-monitor.png"), 202, 178, 864, 648)
                    .knob("Contrast", 1267, 639, KNOB_RADIUS, value -> contrast = value)
                    .knob("Brightness", 1267, 756, KNOB_RADIUS, value -> brightness = value);
        } else {
            screen.background(DisplayWindow.class.getResource("ibm-5153-monitor.png"), 198, 148, 912, 684)
                    .knobSwitch("Power", 1310, 579, KNOB_RADIUS, this::power)
                    .knob("Contrast", 1310, 686, KNOB_RADIUS, value -> contrast = value)
                    .knob("Brightness", 1310, 796, KNOB_RADIUS, value -> brightness = value);
        }
        if (keyboard == null) {
            keyboardPanel = null;
        } else {
            Panel controls = window.row();
            keyboardPanel = new KeyboardPanel(window.row(), keyboard, screen::focus);
            controls.toggleButton("Keyboard")
                    .icon(DisplayWindow.class.getResource("keyboard.svg"))
                    .tooltip("Show the keyboard of the IBM PC/XT")
                    .onChange(this::showKeyboard);
            screen.onKey(keyboard);
            window.onKey(keyboard);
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
            refreshing.scheduleWithFixedDelay(this::refresh, 0, REFRESH_MILLIS, TimeUnit.MILLISECONDS);
        }
        window.show();
        screen.focus();
    }

    private void showKeyboard(boolean visible) {
        if (!visible) {
            releaseKeys();
        }
        keyboardPanel.visible(visible);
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
        keyboardPanel.clearModifiers();
    }

    private void power(boolean on) {
        powered = on;
        screen.lamp(1306, 498, 10, on);
    }

    private void refresh() {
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
}
