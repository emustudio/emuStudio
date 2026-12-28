/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston.gui;

import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.kempston.KempstonJoystick;

import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Window which shows movements of the joystick. Keys pressed in it control the joystick, too.
 */
public class JoystickWindow {
    private static final int REDRAW_MILLIS = 20;

    private final KempstonJoystick joystick;
    private final Window window;
    private final PixelScreen screen;
    private ScheduledExecutorService redrawing; // null if the window is closed
    private volatile int shownState;

    /**
     * Creates the window.
     *
     * @param title    title of the plugin
     * @param gui      GUI
     * @param joystick joystick
     */
    public JoystickWindow(String title, GUI gui, KempstonJoystick joystick) {
        this.joystick = Objects.requireNonNull(joystick);
        this.window = gui.window(title);
        this.screen = window.pixelScreen(JoystickPicture.WIDTH, JoystickPicture.HEIGHT).grow().onKey(joystick);
        screen.draw(JoystickPicture.draw(shownState));
        window.label("Up: " + joystick.getKey(KempstonJoystick.UP)
                + " · Down: " + joystick.getKey(KempstonJoystick.DOWN)
                + " · Left: " + joystick.getKey(KempstonJoystick.LEFT)
                + " · Right: " + joystick.getKey(KempstonJoystick.RIGHT)).center().style(Style.MUTED);
        window.label("Fire: " + joystick.getKey(KempstonJoystick.FIRE)).center().style(Style.MUTED);
        window.onKey(joystick).onClose(this::closed);
    }

    /**
     * Opens the window, or brings it to the front.
     */
    public void show() {
        window.show();
        screen.focus();
        if (redrawing == null) {
            redrawing = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "kempston-window");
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
        int state = joystick.getState();
        if (state != shownState) {
            shownState = state;
            screen.draw(JoystickPicture.draw(state));
        }
    }
}
