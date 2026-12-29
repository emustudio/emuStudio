/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.formdev.flatlaf.util.UIScale;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;

/**
 * The logo of emuStudio, a computer which has a computer on its screen. A click dives into the screen.
 * <p>
 * Shapes are the same as in {@code resources/logo/website.svg}. The computer on the screen is the whole logo made smaller
 * by {@link #RATIO}, with swapped colors. Therefore, the logo looks the same again after each two levels of the dive.
 */
final class LogoView extends JComponent {
    private static final double LOGO_WIDTH = 294.545;
    private static final double LOGO_HEIGHT = 286.545;
    private static final int WIDTH = 128;

    private static final double RATIO = 0.3125;
    // the point which stays in place during the dive
    private static final double CENTER_X = 146.636;
    private static final double CENTER_Y = 68.091;

    private static final Stroke OUTLINE = new BasicStroke(14.545f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final Shape MONITOR = new Rectangle2D.Double(67, 7, 160, 160);
    private static final Shape SCREEN = new Rectangle2D.Double(88.818, 28.818, 116.364, 116.364);
    private static final Shape CASE = new Rectangle2D.Double(7, 199, 280, 80);
    private static final Shape DRIVE = new Rectangle2D.Double(180.333, 227.571, 78.095, 11.429);
    private static final double LED_SIZE = 11.429;
    private static final double LED_DISTANCE = 16.8;

    private static final double MIN_COMPUTER_WIDTH = 0.1; // relative to the logo; smaller ones would be only blots
    private static final int LEVELS = 4;
    private static final long DIVE_NANOS = 6_000_000_000L;
    private static final int FRAME_MILLIS = 16;

    private final Timer timer = new Timer(FRAME_MILLIS, e -> nextFrame());
    private long diveStart;
    private double depth;

    /**
     * @param onDive called when the user starts the dive
     */
    LogoView(Runnable onDive) {
        setPreferredSize(UIScale.scale(new Dimension(WIDTH, (int) Math.ceil(WIDTH * LOGO_HEIGHT / LOGO_WIDTH))));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && !timer.isRunning()) {
                    diveStart = System.nanoTime();
                    timer.start();
                    onDive.run();
                }
            }
        });
    }

    /**
     * @param depth how many screens are between the viewer and the first computer; it can be in the middle of one
     */
    void setDepth(double depth) {
        this.depth = depth;
        repaint();
    }

    @Override
    public void removeNotify() {
        timer.stop();
        super.removeNotify();
    }

    private void nextFrame() {
        double time = Math.min(1, (System.nanoTime() - diveStart) / (double) DIVE_NANOS);
        setDepth(LEVELS * time * time * (3 - 2 * time)); // slow at the beginning and at the end
        if (time == 1) {
            timer.stop();
        }
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        double scale = Math.min(getWidth() / LOGO_WIDTH, getHeight() / LOGO_HEIGHT);
        g.scale(scale, scale);

        double size = Math.pow(RATIO, -(depth % 2));
        zoom(g, size);
        for (boolean swapped = false; size > MIN_COMPUTER_WIDTH; size *= RATIO, swapped = !swapped) {
            g.setColor(swapped ? getBackground() : getForeground());
            paintComputer(g);
            zoom(g, RATIO);
        }
        g.dispose();
    }

    private static void zoom(Graphics2D g, double size) {
        g.translate(CENTER_X, CENTER_Y);
        g.scale(size, size);
        g.translate(-CENTER_X, -CENTER_Y);
    }

    private static void paintComputer(Graphics2D g) {
        g.setStroke(OUTLINE);
        g.draw(MONITOR);
        g.fill(SCREEN);
        g.draw(CASE);
        g.fill(DRIVE);
        for (int i = 0; i < 9; i++) {
            g.fill(new Ellipse2D.Double(
                    27.26 + (i % 3) * LED_DISTANCE, 216.314 + (i / 3) * LED_DISTANCE, LED_SIZE, LED_SIZE
            ));
        }
    }
}
