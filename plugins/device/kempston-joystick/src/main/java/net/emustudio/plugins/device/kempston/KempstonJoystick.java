/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.zxspectrum.ula.api.KempstonInputContext;

import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/** Kempston port state from bound host keys and an optional Linux gamepad. */
final class KempstonJoystick implements DeviceContext<Integer, Integer>, KempstonInputContext {
    static final int PORT = 0x1F;

    /** Declared in Kempston bit order: bit 0 is right, bit 4 is fire. */
    enum Control {
        RIGHT(KeyEvent.VK_RIGHT), LEFT(KeyEvent.VK_LEFT), DOWN(KeyEvent.VK_DOWN), UP(KeyEvent.VK_UP), FIRE(KeyEvent.VK_SPACE);

        final int mask = 1 << ordinal();
        private final int defaultKey;

        Control(int defaultKey) {
            this.defaultKey = defaultKey;
        }

        String label() {
            return name().charAt(0) + name().substring(1).toLowerCase(Locale.ROOT);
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

    /** @param gamepadDirectory joydev directory, or {@code null} for keyboard only */
    KempstonJoystick(PluginSettings settings, Path gamepadDirectory) {
        this.settings = settings;
        this.gamepadDirectory = gamepadDirectory;
        for (Control control : Control.values()) {
            keys.put(control, settings.getInt(control.setting()).orElse(control.defaultKey));
        }
    }

    @Override
    public synchronized void setActive(boolean active) {
        if (this.active == active) {
            return;
        }
        this.active = active;
        keyboardState = 0;
        if (gamepad != null) {
            gamepad.close();
        }
        gamepad = active && gamepadDirectory != null ? new LinuxGamepad(gamepadDirectory) : null;
    }

    synchronized int getKey(Control control) {
        return keys.get(control);
    }

    synchronized void setKeys(Map<Control, Integer> bindings) {
        keyboardState = 0;
        bindings.forEach((control, key) -> {
            settings.set(control.setting(), key);
            keys.put(control, key);
        });
    }

    @Override
    public synchronized boolean onKeyEvent(KeyEvent event) {
        boolean pressed = event.getID() == KeyEvent.KEY_PRESSED;
        if (!active || (!pressed && event.getID() != KeyEvent.KEY_RELEASED)) {
            return false;
        }
        int mask = 0;
        for (Map.Entry<Control, Integer> binding : keys.entrySet()) {
            if (binding.getValue() == event.getKeyCode()) {
                mask |= binding.getKey().mask;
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

    @Override
    public boolean canWrite(int port) {
        return false;
    }

    @Override
    public Class<Integer> getReadType() {
        return Integer.class;
    }

    @Override
    public Class<Integer> getWriteType() {
        return Integer.class;
    }

    @Override
    public String getName() {
        return "Kempston joystick";
    }
}
