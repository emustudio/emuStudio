/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus.api;

import net.emustudio.emulib.ui.KeyListener;

/**
 * Keys of a joystick interface, which are pressed in the window of another device.
 */
public interface JoystickKeys extends KeyListener {

    /**
     * The window started or stopped passing keys to the joystick, e.g. because it got or lost the focus. When it stops,
     * the joystick releases everything.
     *
     * @param focused true if the window passes keys now
     */
    void focusChanged(boolean focused);
}
