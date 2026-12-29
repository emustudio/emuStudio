/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.spaceinvaders;

import net.emustudio.emulib.ui.Key;

import java.util.Arrays;
import java.util.Optional;

/**
 * Buttons and switches of the cabinet.
 * <p>
 * The cabinet has controls for each player, and the game reads those of the player whose turn it is. Here both players
 * share one set of keys, so the controls of a player are connected to both input ports.
 */
public enum Control {
    COIN(0x01, 0, Key.Code.C),
    START_1(0x04, 0, Key.Code.DIGIT_1),
    START_2(0x02, 0, Key.Code.DIGIT_2),
    FIRE(0x10, 0x10, Key.Code.SPACE),
    LEFT(0x20, 0x20, Key.Code.LEFT),
    RIGHT(0x40, 0x40, Key.Code.RIGHT),
    TILT(0, 0x04, Key.Code.T);

    final int input1; // bits in port 1
    final int input2; // bits in port 2
    private final Key.Code key;

    Control(int input1, int input2, Key.Code key) {
        this.input1 = input1;
        this.input2 = input2;
        this.key = key;
    }

    /**
     * Finds the control of a key.
     *
     * @param key key
     * @return control, or empty if the key does not control anything
     */
    static Optional<Control> of(Key.Code key) {
        return Arrays.stream(values()).filter(control -> control.key == key).findFirst();
    }
}
