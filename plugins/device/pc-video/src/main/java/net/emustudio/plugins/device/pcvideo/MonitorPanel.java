/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.plugins.device.pcvideo.api.VideoContext;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.awt.image.RescaleOp;
import java.io.IOException;
import java.util.Map;

/**
 * Displays the guest raster inside a front-on IBM CRT bezel.
 */
final class MonitorPanel extends JPanel {
    private static final int KNOB_RADIUS = 36;
    private static final int KNOB_FACE_RADIUS = 24;
    private static final double CENTER_LEVEL = 0.5;

    private enum Control {
        POWER("Power"), CONTRAST("Contrast (drag or scroll)"), BRIGHTNESS("Brightness (drag or scroll)");

        final String tooltip;

        Control(String tooltip) {
            this.tooltip = tooltip;
        }
    }

    private final VideoContext video;
    private final BufferedImage bezel;
    private final Rectangle raster;
    private final Map<Control, Point> knobs;
    private boolean powered = true;
    private double contrast = CENTER_LEVEL;
    private double brightness = CENTER_LEVEL;

    MonitorPanel(VideoContext video) {
        this.video = video;
        boolean monochrome = video.isMonochrome();
        // Raster bounds in bezel pixels, inset so the curved glass leaves every guest pixel visible.
        if (monochrome) {
            bezel = loadBezel("ibm-5151-monitor.png");
            raster = new Rectangle(202, 178, 864, 648);
            knobs = Map.of(Control.CONTRAST, new Point(1267, 639), Control.BRIGHTNESS, new Point(1267, 756));
        } else {
            bezel = loadBezel("ibm-5153-monitor.png");
            raster = new Rectangle(198, 148, 912, 684);
            knobs = Map.of(Control.POWER, new Point(1310, 579), Control.CONTRAST, new Point(1310, 686),
                    Control.BRIGHTNESS, new Point(1310, 796));
        }
        setBackground(new Color(0x171817));
        // At native bezel size the 80-column MDA raster gives each character 10.8 px of width.
        int width = monochrome ? bezel.getWidth() : 1020;
        setPreferredSize(new Dimension(width, width * bezel.getHeight() / bezel.getWidth()));

        ControlMouseHandler mouse = new ControlMouseHandler();
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
        ToolTipManager.sharedInstance().registerComponent(this);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            double scale = bezelScale();
            g.transform(bezelTransform(scale));
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(bezel, 0, 0, null);
            paintKnob(g, Control.CONTRAST, 270 * (contrast - CENTER_LEVEL));
            paintKnob(g, Control.BRIGHTNESS, 270 * (brightness - CENTER_LEVEL));
            if (powered) {
                paintRaster(g, scale);
            } else {
                paintKnob(g, Control.POWER, -70);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(new Color(0, 0, 0, 190));
                g.fillOval(1296, 488, 20, 20);
            }
        } finally {
            g.dispose();
        }
    }

    private void paintRaster(Graphics2D g, double scale) {
        BufferedImage frame = video.image();
        if (contrast != CENTER_LEVEL || brightness != CENTER_LEVEL) {
            frame = new RescaleOp((float) (2 * contrast), (float) (128 * (brightness - CENTER_LEVEL)), null)
                    .filter(frame, null);
        }
        boolean reduced = raster.width * scale < frame.getWidth() || raster.height * scale < frame.getHeight();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, reduced ? RenderingHints.VALUE_INTERPOLATION_BILINEAR
                : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(frame, raster.x, raster.y, raster.width, raster.height, null);
    }

    private void paintKnob(Graphics2D g, Control control, double degrees) {
        if (degrees == 0) return;
        Point center = knobs.get(control);
        Graphics2D face = (Graphics2D) g.create();
        try {
            face.clip(new Ellipse2D.Double(center.x - KNOB_FACE_RADIUS, center.y - KNOB_FACE_RADIUS,
                    2 * KNOB_FACE_RADIUS, 2 * KNOB_FACE_RADIUS));
            face.rotate(Math.toRadians(degrees), center.x, center.y);
            face.drawImage(bezel, 0, 0, null);
        } finally {
            face.dispose();
        }
    }

    private double bezelScale() {
        return Math.min((double) getWidth() / bezel.getWidth(), (double) getHeight() / bezel.getHeight());
    }

    private AffineTransform bezelTransform(double scale) {
        AffineTransform transform = AffineTransform.getTranslateInstance(
                (getWidth() - bezel.getWidth() * scale) / 2, (getHeight() - bezel.getHeight() * scale) / 2);
        transform.scale(scale, scale);
        return transform;
    }

    private Control controlAt(MouseEvent event) {
        double scale = bezelScale();
        AffineTransform transform = bezelTransform(scale);
        for (var knob : knobs.entrySet()) {
            if (transform.transform(knob.getValue(), null).distance(event.getPoint()) < KNOB_RADIUS * scale) {
                return knob.getKey();
            }
        }
        return null;
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        Control control = controlAt(event);
        return control == null ? null : control.tooltip;
    }

    private static boolean isAdjustable(Control control) {
        return control == Control.CONTRAST || control == Control.BRIGHTNESS;
    }

    private void adjust(Control control, double change) {
        if (control == Control.CONTRAST) {
            contrast = Math.max(0, Math.min(1, contrast + change));
        } else {
            brightness = Math.max(0, Math.min(1, brightness + change));
        }
        repaint();
    }

    private final class ControlMouseHandler extends MouseAdapter {
        private Control dragged;
        private int lastY;

        @Override
        public void mouseMoved(MouseEvent event) {
            setCursor(controlAt(event) == null ? Cursor.getDefaultCursor()
                    : Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        public void mousePressed(MouseEvent event) {
            requestFocusInWindow();
            if (SwingUtilities.isLeftMouseButton(event)) {
                Control control = controlAt(event);
                if (isAdjustable(control)) {
                    dragged = control;
                    lastY = event.getY();
                }
            }
        }

        @Override
        public void mouseClicked(MouseEvent event) {
            if (SwingUtilities.isLeftMouseButton(event) && controlAt(event) == Control.POWER) {
                powered = !powered;
                repaint();
            }
        }

        @Override
        public void mouseDragged(MouseEvent event) {
            if (dragged != null) {
                adjust(dragged, (lastY - event.getY()) / 150.0);
                lastY = event.getY();
            }
        }

        @Override
        public void mouseReleased(MouseEvent event) {
            if (SwingUtilities.isLeftMouseButton(event)) dragged = null;
        }

        @Override
        public void mouseWheelMoved(MouseWheelEvent event) {
            Control control = controlAt(event);
            if (isAdjustable(control)) {
                adjust(control, -0.08 * event.getPreciseWheelRotation());
                event.consume();
            }
        }
    }

    private static BufferedImage loadBezel(String name) {
        try (var input = MonitorPanel.class.getResourceAsStream(name)) {
            if (input == null) throw new IOException("Missing " + name);
            BufferedImage image = ImageIO.read(input);
            if (image == null) throw new IOException("Invalid " + name);
            return image;
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot load the IBM monitor background", failure);
        }
    }
}
