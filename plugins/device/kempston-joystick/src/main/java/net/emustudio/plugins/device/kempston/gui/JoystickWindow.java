/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.kempston.KempstonJoystick;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Window which shows movements of the joystick, in a text terminal by lamps. Keys pressed in it control the joystick, too.
 */
public class JoystickWindow {
    private static final int REDRAW_MILLIS = 20;

    private final KempstonJoystick joystick;
    private final Window window;
    private final PixelScreen screen; // null in a text terminal
    private final Map<Integer, Lamp> lamps = new LinkedHashMap<>(); // by bits; empty if there is the screen
    private ScheduledExecutorService redrawing; // null if the window is closed
    private volatile int shownState;

    /**
     * Creates the window.
     *
     * @param title          title of the plugin
     * @param applicationApi application API
     * @param joystick       joystick
     */
    public JoystickWindow(String title, ApplicationApi applicationApi, KempstonJoystick joystick) {
        this.joystick = Objects.requireNonNull(joystick);
        this.window = applicationApi.getGUI().window(title);
        if (applicationApi.getRunMode().isGui()) {
            this.screen = window.pixelScreen(JoystickPicture.WIDTH, JoystickPicture.HEIGHT).grow().onKey(joystick);
        } else {
            this.screen = null;
            Panel row = window.row();
            lamps.put(KempstonJoystick.UP, row.lamp("Up"));
            lamps.put(KempstonJoystick.DOWN, row.lamp("Down"));
            lamps.put(KempstonJoystick.LEFT, row.lamp("Left"));
            lamps.put(KempstonJoystick.RIGHT, row.lamp("Right"));
            lamps.put(KempstonJoystick.FIRE, row.lamp("Fire"));
        }
        draw(shownState);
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
        if (screen != null) {
            screen.focus();
        }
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
            draw(state);
        }
    }

    private void draw(int state) {
        if (screen != null) {
            screen.draw(JoystickPicture.draw(state));
        }
        lamps.forEach((bit, lamp) -> lamp.on((state & bit) != 0));
    }
}
