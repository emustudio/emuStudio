/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston.gui;

import org.junit.Test;

import static net.emustudio.plugins.device.kempston.KempstonJoystick.*;
import static net.emustudio.plugins.device.kempston.gui.JoystickPicture.*;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class JoystickPictureTest {

    @Test
    public void testStickMovesToPressedDirections() {
        assertStick(0, 0, 0);
        assertStick(RIGHT, 1, 0);
        assertStick(LEFT, -1, 0);
        assertStick(DOWN, 0, 1);
        assertStick(UP, 0, -1);
        assertStick(UP | RIGHT, 1, -1);
        assertStick(DOWN | LEFT, -1, 1);
        assertStick(LEFT | RIGHT, 0, 0);
        assertStick(FIRE, 0, 0);
    }

    @Test
    public void testPressedDirectionsAndFireAreLit() {
        assertLit(0);
        for (int bit = RIGHT; bit <= FIRE; bit <<= 1) {
            assertLit(bit);
        }
        assertLit(UP | LEFT | FIRE);
    }

    private static void assertStick(int state, int dx, int dy) {
        int[] pixels = draw(state);
        long x = 0;
        long y = 0;
        int count = 0;
        for (int i = 0; i < pixels.length; i++) {
            if ((pixels[i] & 0xFFFFFF) == KNOB) {
                x += i % WIDTH;
                y += i / WIDTH;
                count++;
            }
        }
        // The knob has a highlight, so its middle is not exact.
        int[] moved = {sign((double) x / count - STICK_X), sign((double) y / count - MIDDLE_Y)};
        assertArrayEquals("State " + state, new int[]{dx, dy}, moved);
    }

    private static int sign(double distance) {
        return Math.abs(distance) < 5 ? 0 : (int) Math.signum(distance);
    }

    private static void assertLit(int state) {
        int[] pixels = draw(state);
        assertColor(state, FIRE, pixels, FIRE_X, MIDDLE_Y);
        assertColor(state, UP, pixels, STICK_X, MIDDLE_Y - ARROW_DISTANCE);
        assertColor(state, DOWN, pixels, STICK_X, MIDDLE_Y + ARROW_DISTANCE);
        assertColor(state, LEFT, pixels, STICK_X - ARROW_DISTANCE, MIDDLE_Y);
        assertColor(state, RIGHT, pixels, STICK_X + ARROW_DISTANCE, MIDDLE_Y);
    }

    private static void assertColor(int state, int bit, int[] pixels, int x, int y) {
        assertEquals("State " + state + ", bit " + bit, (state & bit) != 0 ? LIT : DARK, pixels[y * WIDTH + x] & 0xFFFFFF);
    }
}
