/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910.gui;

import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.ay38910.Ay38910Chip;

import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Window with the waveform and the volume.
 */
public class SoundWindow {
    private static final int REDRAW_MILLIS = 33;

    private final Ay38910Chip chip;
    private final Window window;
    private final PixelScreen screen;
    private ScheduledExecutorService redrawing; // null if the window is closed

    /**
     * Creates the window.
     *
     * @param title title of the plugin
     * @param gui   GUI
     * @param chip  chip
     */
    public SoundWindow(String title, GUI gui, Ay38910Chip chip) {
        this.chip = Objects.requireNonNull(chip);
        this.window = gui.window(title);
        this.screen = window.pixelScreen(Waveform.WIDTH, Waveform.HEIGHT).grow();
        window.slider("Volume", 0, Ay38910Chip.MAX_VOLUME)
                .value(chip.getVolume())
                .onChange(chip::setVolume);
        window.onClose(this::closed);
    }

    /**
     * Opens the window, or brings it to the front.
     */
    public void show() {
        window.show();
        if (redrawing == null) {
            redrawing = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "ay38910-waveform");
                thread.setDaemon(true);
                return thread;
            });
            redrawing.scheduleWithFixedDelay(this::redraw, 0, REDRAW_MILLIS, TimeUnit.MILLISECONDS);
        }
    }

    private void closed() {
        if (redrawing != null) {
            redrawing.shutdownNow();
            redrawing = null;
        }
    }

    private void redraw() {
        screen.draw(Waveform.draw(chip.getWaveform(), Ay38910Chip.MAX_AMPLITUDE));
    }
}
