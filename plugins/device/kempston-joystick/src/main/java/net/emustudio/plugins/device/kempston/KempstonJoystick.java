/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.device.DeviceContext;

import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

final class KempstonJoystick implements DeviceContext<Integer, Integer> {
    static final int PORT = 0x1F;

    enum Control {
        RIGHT("Right", 0x01, KeyEvent.VK_RIGHT),
        LEFT("Left", 0x02, KeyEvent.VK_LEFT),
        DOWN("Down", 0x04, KeyEvent.VK_DOWN),
        UP("Up", 0x08, KeyEvent.VK_UP),
        FIRE("Fire", 0x10, KeyEvent.VK_SPACE);

        final String label;
        final int mask;
        private final int defaultKey;

        Control(String label, int mask, int defaultKey) {
            this.label = label;
            this.mask = mask;
            this.defaultKey = defaultKey;
        }

        private String setting() {
            return name().toLowerCase(Locale.ROOT) + "Key";
        }
    }

    private final PluginSettings settings;
    private final Path gamepadDirectory;
    private final Map<Control, Integer> keys = new EnumMap<>(Control.class);
    private volatile int keyboardState;
    private volatile LinuxGamepad gamepad;
    private boolean active;

    KempstonJoystick(PluginSettings settings) {
        this(settings, LinuxGamepad.defaultDirectory());
    }

    KempstonJoystick(PluginSettings settings, Path gamepadDirectory) {
        this.settings = settings;
        this.gamepadDirectory = gamepadDirectory;
        for (Control control : Control.values()) {
            keys.put(control, settings.getInt(control.setting()).orElse(control.defaultKey));
        }
    }

    synchronized void setActive(boolean active) {
        if (this.active == active) {
            return;
        }
        this.active = active;
        if (active) {
            if (gamepadDirectory != null) {
                gamepad = new LinuxGamepad(gamepadDirectory);
            }
        } else {
            keyboardState = 0;
            LinuxGamepad previous = gamepad;
            gamepad = null;
            if (previous != null) {
                previous.close();
            }
        }
    }

    synchronized int getKey(Control control) {
        return keys.get(control);
    }

    synchronized void setKeys(Map<Control, Integer> bindings) {
        keyboardState = 0;
        for (Control control : Control.values()) {
            int key = bindings.get(control);
            settings.set(control.setting(), key);
            keys.put(control, key);
        }
    }

    synchronized boolean onKeyEvent(KeyEvent event) {
        boolean pressed = event.getID() == KeyEvent.KEY_PRESSED;
        if (!active || (!pressed && event.getID() != KeyEvent.KEY_RELEASED)) {
            return false;
        }
        int mask = 0;
        for (Control control : Control.values()) {
            if (keys.get(control) == event.getKeyCode()) {
                mask |= control.mask;
            }
        }
        keyboardState = pressed ? keyboardState | mask : keyboardState & ~mask;
        return mask != 0;
    }

    @Override
    public Integer readData(int portAddress) {
        LinuxGamepad pad = gamepad;
        return keyboardState | (pad == null ? 0 : pad.state());
    }

    @Override
    public void writeData(int portAddress, Integer data) {
        // The interface only responds to reads.
    }

    @Override public Class<Integer> getReadType() { return Integer.class; }
    @Override public Class<Integer> getWriteType() { return Integer.class; }
    @Override public String getName() { return "Kempston joystick"; }
}
