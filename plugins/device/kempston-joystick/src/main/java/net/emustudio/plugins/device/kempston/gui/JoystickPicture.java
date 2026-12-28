/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

import static net.emustudio.plugins.device.kempston.KempstonJoystick.*;

/**
 * Draws the joystick from above: the fire button on the left and the stick on the right.
 */
class JoystickPicture {
    static final int WIDTH = 360;
    static final int HEIGHT = 240;
    static final int FIRE_X = 76;
    static final int STICK_X = 236;
    static final int MIDDLE_Y = HEIGHT / 2;
    static final int KNOB = 0xD9363E;
    static final int LIT = 0x4DD6B2;
    static final int DARK = 0x2D394F;
    private static final int BACKGROUND = 0x0E121C;
    private static final int BASE = 0x1B2332;
    private static final int SHAFT = 0x6B7A93;
    private static final int KNOB_LIGHT = 0xF08A8F;

    private static final int BASE_RADIUS = 68;
    private static final int HOLE_RADIUS = 20;
    private static final int KNOB_RADIUS = 26;
    private static final int FIRE_RADIUS = 28;
    private static final int TILT = 36;
    static final int ARROW_DISTANCE = 88;
    private static final int ARROW_SIZE = 10;

    private JoystickPicture() {
    }

    /**
     * Draws the joystick.
     *
     * @param state pressed directions and fire, bits as in the port of the joystick
     * @return pixels, {@value #WIDTH} x {@value #HEIGHT}
     */
    static int[] draw(int state) {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(BACKGROUND));
            g.fillRect(0, 0, WIDTH, HEIGHT);
            drawFire(g, (state & FIRE) != 0);
            drawArrow(g, 0, -1, (state & UP) != 0);
            drawArrow(g, 0, 1, (state & DOWN) != 0);
            drawArrow(g, -1, 0, (state & LEFT) != 0);
            drawArrow(g, 1, 0, (state & RIGHT) != 0);
            drawStick(g, direction(state, LEFT, RIGHT), direction(state, UP, DOWN));
        } finally {
            g.dispose();
        }
        return image.getRGB(0, 0, WIDTH, HEIGHT, null, 0, WIDTH);
    }

    private static int direction(int state, int negative, int positive) {
        return ((state & positive) != 0 ? 1 : 0) - ((state & negative) != 0 ? 1 : 0);
    }

    private static void drawFire(Graphics2D g, boolean pressed) {
        fillCircle(g, BASE, FIRE_X, MIDDLE_Y, FIRE_RADIUS + 10);
        fillCircle(g, pressed ? LIT : DARK, FIRE_X, MIDDLE_Y, FIRE_RADIUS);
    }

    private static void drawArrow(Graphics2D g, int dx, int dy, boolean pressed) {
        int x = STICK_X + dx * ARROW_DISTANCE;
        int y = MIDDLE_Y + dy * ARROW_DISTANCE;
        int[] xs = {x + dx * ARROW_SIZE, x - dx * ARROW_SIZE + dy * ARROW_SIZE, x - dx * ARROW_SIZE - dy * ARROW_SIZE};
        int[] ys = {y + dy * ARROW_SIZE, y - dy * ARROW_SIZE + dx * ARROW_SIZE, y - dy * ARROW_SIZE - dx * ARROW_SIZE};
        g.setColor(new Color(pressed ? LIT : DARK));
        g.fillPolygon(xs, ys, xs.length);
    }

    private static void drawStick(Graphics2D g, int dx, int dy) {
        double tilt = dx != 0 && dy != 0 ? TILT / Math.sqrt(2) : TILT; // the gate is round
        int x = STICK_X + (int) Math.round(dx * tilt);
        int y = MIDDLE_Y + (int) Math.round(dy * tilt);
        fillCircle(g, BASE, STICK_X, MIDDLE_Y, BASE_RADIUS);
        fillCircle(g, BACKGROUND, STICK_X, MIDDLE_Y, HOLE_RADIUS);
        g.setColor(new Color(SHAFT));
        g.setStroke(new BasicStroke(14, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine(STICK_X, MIDDLE_Y, x, y);
        fillCircle(g, KNOB, x, y, KNOB_RADIUS);
        fillCircle(g, KNOB_LIGHT, x - 9, y - 9, 5);
    }

    private static void fillCircle(Graphics2D g, int color, int x, int y, int radius) {
        g.setColor(new Color(color));
        g.fillOval(x - radius, y - radius, 2 * radius, 2 * radius);
    }
}
