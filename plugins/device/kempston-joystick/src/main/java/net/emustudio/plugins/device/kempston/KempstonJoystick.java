/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston;

import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.plugins.device.zxspectrum.bus.api.JoystickKeys;
import net.emustudio.plugins.device.zxspectrum.bus.api.PortDevice;
import net.jcip.annotations.ThreadSafe;

import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

/**
 * Joystick in the Kempston interface, controlled by keys and by a gamepad.
 * <p>
 * The gamepad works only while a window sends its keys to the joystick and has the focus, so it does not play when the
 * user works with another application.
 */
@ThreadSafe
public class KempstonJoystick implements PortDevice, JoystickKeys {
    static final int PORT = 0x1F;
    public static final int RIGHT = 1;
    public static final int LEFT = 2;
    public static final int DOWN = 4;
    public static final int UP = 8;
    public static final int FIRE = 16;

    private final Map<Key.Code, Integer> keys;
    private final IntSupplier gamepad;
    private final BooleanSupplier disabled;
    private volatile int pressed; // written by UI thread only
    private volatile boolean gamepadUsed;

    /**
     * Creates the joystick.
     *
     * @param keys     bits of the port for each key of the joystick
     * @param gamepad  returns bits of the port pressed on the gamepad
     * @param disabled tells whether another device uses the port now
     */
    KempstonJoystick(Map<Key.Code, Integer> keys, IntSupplier gamepad, BooleanSupplier disabled) {
        this.keys = Map.copyOf(keys);
        this.gamepad = Objects.requireNonNull(gamepad);
        this.disabled = Objects.requireNonNull(disabled);
    }

    /**
     * Returns pressed directions and the fire button, no matter whether by keys or by the gamepad.
     *
     * @return bits as in the port of the joystick
     */
    public int getState() {
        return gamepadUsed ? pressed | gamepad.getAsInt() : pressed;
    }

    /**
     * Returns the key which controls a direction or the fire button.
     *
     * @param bit bit of the port, e.g. {@link #UP}
     * @return key
     */
    public Key.Code getKey(int bit) {
        return keys.entrySet().stream()
                .filter(entry -> (entry.getValue() & bit) != 0)
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow();
    }

    @Override
    public boolean keyChanged(KeyEvent event) {
        Integer bits = keys.get(event.getKey().getCode());
        if (bits == null) {
            return false;
        }
        pressed = event.isPressed() ? pressed | bits : pressed & ~bits;
        return true;
    }

    @Override
    public void focusChanged(boolean focused) {
        gamepadUsed = focused;
        if (!focused) {
            pressed = 0;
        }
    }

    @Override
    public boolean canRead(int port) {
        return !disabled.getAsBoolean();
    }

    @Override
    public boolean canWrite() {
        return false;
    }

    @Override
    public boolean canWrite(int port) {
        return false;
    }

    @Override
    public Byte read(int port) {
        return (byte) getState();
    }

    @Override
    public void write(int port, Byte value) {
        throw new UnsupportedOperationException("The joystick cannot be written");
    }
}
