/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100.gui;

import net.emustudio.plugins.device.vt100.Display;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.Timer;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.awt.image.BufferStrategy;

import static java.awt.RenderingHints.*;
import static net.emustudio.plugins.device.vt100.VideoAttribute.*;

class DisplayCanvas extends Canvas {
    private static final Logger LOGGER = LoggerFactory.getLogger(DisplayCanvas.class);
    private static final Color FOREGROUND = Color.WHITE;
    private static final Color BACKGROUND = Color.BLACK;

    private final Display display;
    private final Timer repaintTimer = new Timer(1000 / 60, e -> paintCycle());
    private final Font[] fonts = new Font[4]; // index: bold | italic << 1
    private long paintedVersion = -1;
    private Dimension paintedSize = new Dimension();

    DisplayCanvas(Display display) {
        this.display = display;
        setForeground(FOREGROUND);
        setBackground(BACKGROUND);
        fonts[0] = new Font("Monospaced", Font.PLAIN, 14);
        fonts[1] = fonts[0].deriveFont(Font.BOLD);
        fonts[2] = fonts[0].deriveFont(Font.ITALIC);
        fonts[3] = fonts[0].deriveFont(Font.BOLD | Font.ITALIC);
        setFont(fonts[0]);

        repaintTimer.setCoalesce(true);
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                updatePainting();
            }
        });
    }

    private void updatePainting() {
        if (!EventQueue.isDispatchThread()) {
            EventQueue.invokeLater(this::updatePainting);
        } else if (isShowing()) {
            repaintTimer.start();
        } else {
            repaintTimer.stop();
            // AWT can retain the strategy after removing the canvas peer.
            BufferStrategy strategy = getBufferStrategy();
            if (strategy != null) {
                strategy.dispose();
            }
        }
    }

    private void paintCycle() {
        if (!isShowing()) {
            return;
        }
        try {
            BufferStrategy strategy = getBufferStrategy();
            if (strategy == null) {
                createBufferStrategy(2);
                strategy = getBufferStrategy();
                paintedVersion = -1;
            }
            long version = display.version();
            Dimension size = getSize();
            if (version != paintedVersion || !size.equals(paintedSize)) {
                paintedVersion = version;
                paintedSize = size;
                paint(strategy, display.frame(), size);
            }
        } catch (RuntimeException e) {
            if (isShowing()) {
                LOGGER.warn("Could not paint VT100 display", e);
            }
        }
    }

    private void paint(BufferStrategy strategy, Display.Frame frame, Dimension size) {
        do {
            do {
                Graphics2D graphics = (Graphics2D) strategy.getDrawGraphics();
                try {
                    paintFrame(graphics, frame, size);
                } finally {
                    graphics.dispose();
                }
            } while (strategy.contentsRestored());
            strategy.show();
        } while (strategy.contentsLost());
    }

    private void paintFrame(Graphics2D graphics, Display.Frame frame, Dimension size) {
        graphics.setColor(BACKGROUND);
        graphics.fillRect(0, 0, size.width, size.height);
        graphics.setRenderingHint(KEY_RENDERING, VALUE_RENDER_QUALITY);
        graphics.setRenderingHint(KEY_FRACTIONALMETRICS, VALUE_FRACTIONALMETRICS_ON);
        graphics.setRenderingHint(KEY_INTERPOLATION, VALUE_INTERPOLATION_BICUBIC);
        graphics.setRenderingHint(KEY_COLOR_RENDERING, VALUE_COLOR_RENDER_QUALITY);
        graphics.setRenderingHint(KEY_TEXT_ANTIALIASING, VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(KEY_ANTIALIASING, VALUE_ANTIALIAS_ON);
        graphics.setRenderingHint(KEY_STROKE_CONTROL, VALUE_STROKE_NORMALIZE);
        graphics.setFont(fonts[0]);

        FontMetrics metrics = graphics.getFontMetrics();
        int lineHeight = metrics.getHeight();
        int ascent = metrics.getAscent();
        double charWidth = fonts[0].getStringBounds("M", metrics.getFontRenderContext()).getWidth();

        for (int y = 0; y < frame.rows; y++) {
            for (int x = 0; x < frame.columns; x++) {
                int offset = y * frame.columns + x;
                char character = frame.characters[offset];
                int attribute = frame.attributes[offset];
                int px = (int) (x * charWidth) + 1;
                int py = y * lineHeight;

                Color background = backgroundColor(attribute);
                if (!background.equals(BACKGROUND)) {
                    graphics.setColor(background);
                    graphics.fillRect(px, py, (int) charWidth + 1, lineHeight);
                }
                graphics.setColor(foregroundColor(attribute));
                if (!has(attribute, HIDDEN) && character != ' ') {
                    graphics.setFont(fonts[(has(attribute, BOLD) ? 1 : 0) | (has(attribute, ITALIC) ? 2 : 0)]);
                    graphics.drawChars(frame.characters, offset, 1, px, py + ascent);
                }
                if (has(attribute, UNDERLINE)) {
                    graphics.drawLine(px, py + ascent + 2, px + (int) charWidth, py + ascent + 2);
                }
                if (has(attribute, STRIKETHROUGH)) {
                    graphics.drawLine(px, py + ascent / 2, px + (int) charWidth, py + ascent / 2);
                }
            }
        }

        graphics.setXORMode(BACKGROUND);
        graphics.setColor(FOREGROUND);
        graphics.fillRect((int) (frame.cursor.x * charWidth) + 1, frame.cursor.y * lineHeight + 5,
                (int) charWidth, lineHeight - 5);
        graphics.setPaintMode();
    }
}
