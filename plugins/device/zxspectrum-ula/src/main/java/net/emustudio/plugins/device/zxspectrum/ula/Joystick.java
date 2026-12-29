/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.jcip.annotations.ThreadSafe;

/**
 * Joystick controlled by arrows and Space of the host keyboard. It is connected to one of the built-in joystick ports of
 * the model, or to none.
 */
@ThreadSafe
public class Joystick implements KeyListener {
    public static final int NOT_CONNECTED = 0;
    private static final int RIGHT = 1;
    private static final int LEFT = 2;
    private static final int DOWN = 4;
    private static final int UP = 8;
    private static final int FIRE = 16;
    private static final int KEYS_12345 = 1 << 3;
    private static final int KEYS_09876 = 1 << 4;

    private final ZxSpectrumBus bus;
    private final ModelProfile.Joystick type;
    private volatile int port = NOT_CONNECTED;
    private volatile int directions;

    public Joystick(ZxSpectrumBus bus) {
        this.bus = bus;
        this.type = bus.getProfile().joystick;
    }

    /**
     * Connects the joystick.
     *
     * @param port joystick port 1 or 2, or {@link #NOT_CONNECTED}
     */
    public void connect(int port) {
        directions = 0;
        if (this.port != NOT_CONNECTED) {
            bus.setJoystickInput(this.port, -1);
        }
        this.port = port;
        sendDirections();
    }

    /**
     * Moves the joystick.
     *
     * @param event key event
     * @return true if the joystick is connected and the key belongs to it
     */
    @Override
    public boolean keyChanged(KeyEvent event) {
        int direction = direction(event);
        if (port == NOT_CONNECTED || direction == 0) {
            return false;
        }
        directions = event.isPressed() ? directions | direction : directions & ~direction;
        sendDirections();
        return true;
    }

    /**
     * Centers the joystick, because the window cannot get the releases of the keys any more.
     */
    public void focusLost() {
        directions = 0;
        sendDirections();
    }

    /**
     * Reads keys pressed by a Sinclair joystick: 6 - 0 in port 1, 1 - 5 in port 2.
     *
     * @param highByte high byte of the port address; zero bits select half-rows
     * @return bits 0-4: keys of all selected half-rows, 0 = pressed; bits 5-7 are 1
     */
    int readKeys(int highByte) {
        if (type != ModelProfile.Joystick.SINCLAIR) {
            return 0xFF;
        }
        int pressed = directions;
        if (port == 1 && (highByte & KEYS_09876) == 0) {
            return ~(bit(pressed, FIRE, 0) | bit(pressed, UP, 1) | bit(pressed, DOWN, 2) | bit(pressed, RIGHT, 3)
                    | bit(pressed, LEFT, 4)) & 0xFF;
        }
        if (port == 2 && (highByte & KEYS_12345) == 0) {
            return ~(bit(pressed, LEFT, 0) | bit(pressed, RIGHT, 1) | bit(pressed, DOWN, 2) | bit(pressed, UP, 3)
                    | bit(pressed, FIRE, 4)) & 0xFF;
        }
        return 0xFF;
    }

    private static int bit(int directions, int direction, int bit) {
        return (directions & direction) == 0 ? 0 : 1 << bit;
    }

    private static int direction(KeyEvent event) {
        switch (event.getKey().getCode()) {
            case RIGHT:
                return RIGHT;
            case LEFT:
                return LEFT;
            case DOWN:
                return DOWN;
            case UP:
                return UP;
            case SPACE:
                return FIRE;
            default:
                return 0;
        }
    }

    private void sendDirections() {
        if (port != NOT_CONNECTED && type != ModelProfile.Joystick.SINCLAIR) {
            bus.setJoystickInput(port, directions);
        }
    }
}
