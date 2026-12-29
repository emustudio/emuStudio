/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.TextScreen;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Window with the screen for a text terminal. Text modes are shown as real characters, and only graphics as pixels. There
 * are no controls, because the keyboard of the computer needs all keys which would move among them.
 */
final class TerminalDisplayWindow {
    private static final int REFRESH_MILLIS = 50;
    private static final int COLUMNS = 80, ROWS = 25;

    private final PcVideo video;
    private final XtKeyboardContext keyboard; // null if there is none
    private final Window window;
    private final TextScreen text;
    private final PixelScreen graphics;
    private final int[] pixels;
    private int columns = COLUMNS, rows = ROWS;
    private volatile boolean textShown = true;
    private ScheduledExecutorService refreshing; // null if the window is closed

    TerminalDisplayWindow(String title, GUI gui, PcVideo video, XtKeyboardContext keyboard) {
        this.video = Objects.requireNonNull(video);
        this.keyboard = keyboard;
        this.pixels = new int[video.width() * video.height()];
        this.window = gui.window(title);
        this.text = window.textScreen(COLUMNS, ROWS);
        this.graphics = window.pixelScreen(video.width(), video.height()).grow().visible(false);
        if (keyboard != null) {
            text.onKey(keyboard).onFocus(this::focusChanged);
            graphics.onKey(keyboard).onFocus(this::focusChanged);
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
        focus();
    }

    /**
     * Shows the current picture on the screen which is suitable for it.
     */
    void refresh() {
        boolean textMode;
        synchronized (video) { // a program can change the mode or the size at any time
            textMode = video.isTextMode();
            if (textMode) {
                drawText();
            } else {
                video.draw(pixels);
            }
        }
        if (!textMode) {
            graphics.draw(pixels);
        }
        if (textMode != textShown) {
            textShown = textMode;
            text.visible(textMode);
            graphics.visible(!textMode);
            focus();
        }
    }

    private void drawText() {
        int newColumns = video.textColumns();
        int newRows = video.textRows();
        if (newColumns != columns || newRows != rows) {
            columns = newColumns;
            rows = newRows;
            text.resize(columns, rows);
        }
        video.drawText(text);
    }

    private void focus() {
        if (textShown) {
            text.focus();
        } else {
            graphics.focus();
        }
    }

    private void closed() {
        refreshing.shutdownNow();
        refreshing = null;
        if (keyboard != null) {
            keyboard.releaseKeys();
        }
    }

    private void focusChanged(boolean focused) {
        if (!focused) {
            keyboard.focusLost();
        }
    }
}
