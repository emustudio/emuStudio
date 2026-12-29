/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.PixelScreenLook;
import net.emustudio.application.ui.PixelScreenWidget;
import net.emustudio.application.ui.ScreenBackground;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

/**
 * Screen of pixels. The picture is enlarged by a whole number, so pixels keep the same size. If the screen has
 * a background, the pixels fill its area and are scaled with it.
 */
final class PixelScreenView extends SwingView<PixelScreenWidget> {
    private static final Logger LOGGER = LoggerFactory.getLogger(PixelScreenView.class);
    private static final int PREFERRED_WIDTH = 512;
    private static final Color AROUND_BACKGROUND = new Color(0x171817);
    private static final Color LAMP_OFF = new Color(0, 0, 0, 190);
    private static final double KNOB_DEGREES = 270; // between the lowest and the highest value
    private static final double SWITCH_OFF_DEGREES = -70;
    private static final double KNOB_REACH = 1.5; // the mouse can be a bit out of a knob
    private static final double DRAG_PIXELS = 150; // between the lowest and the highest value
    private static final int WHEEL_STEP = 8;

    private final Screen screen = new Screen();
    private BufferedImage image;
    private long frame = -1;
    private boolean resized;
    private PixelScreenLook look;
    private ImageIcon background; // null if there are only pixels

    PixelScreenView(PixelScreenWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        screen.setFocusable(true);
        screen.setOpaque(true);
        Mouse mouse = new Mouse();
        screen.addMouseListener(mouse);
        screen.addMouseMotionListener(mouse);
        screen.addMouseWheelListener(mouse);
        screen.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                widget.userFocusGained();
            }

            @Override
            public void focusLost(FocusEvent e) {
                if (!isDisposed()) {
                    widget.userFocusLost();
                }
            }
        });
    }

    @Override
    JComponent component() {
        return screen;
    }

    @Override
    boolean isScaledPicture() {
        return background != null;
    }

    @Override
    void update() {
        resized = false;
        long newFrame = widget.read(frame, this::pixels);
        PixelScreenLook oldLook = look;
        look = widget.getLook();
        if (oldLook == null || look.background != oldLook.background) {
            background = load(look.background);
            resized = true;
        }
        if (resized) {
            updateSize();
            screen.revalidate();
        }
        if (resized || look != oldLook) {
            if (!look.knobs.isEmpty()) {
                ToolTipManager.sharedInstance().registerComponent(screen);
            }
            screen.repaint();
        } else if (newFrame != frame) {
            screen.repaint(pixelsArea());
        }
        frame = newFrame;
    }

    @Override
    void dispose() {
        super.dispose();
        widget.userFocusLost();
    }

    private int[] pixels(int width, int height) {
        if (image == null || image.getWidth() != width || image.getHeight() != height) {
            image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            resized = true;
        }
        return ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    }

    private ImageIcon load(ScreenBackground from) {
        if (from == null) {
            return null;
        }
        ImageIcon picture = SwingIcons.load(from.image);
        if (picture.getIconWidth() < 1 || picture.getIconHeight() < 1) {
            LOGGER.warn("Could not load picture {} of window \"{}\"", from.image, widget.getWindow().getTitle());
            return null;
        }
        return picture;
    }

    private void updateSize() {
        int enlarged = Math.max(1, Math.round((float) PREFERRED_WIDTH / image.getWidth()));
        if (background == null) {
            screen.setPreferredSize(new Dimension(image.getWidth() * enlarged, image.getHeight() * enlarged));
            screen.setMinimumSize(new Dimension(image.getWidth(), image.getHeight()));
            return;
        }
        // Pictures are usually larger than the screen needs
        double scale = Math.min(1, (double) image.getWidth() * enlarged / look.background.width);
        int width = (int) Math.ceil(background.getIconWidth() * scale);
        int height = (int) Math.ceil(background.getIconHeight() * scale);
        screen.setPreferredSize(new Dimension(width, height));
        screen.setMinimumSize(new Dimension(width / 2, height / 2));
    }

    /**
     * @return transformation from the background to the component
     */
    private AffineTransform backgroundTransform() {
        return Parts.fit(screen, background.getIconWidth(), background.getIconHeight());
    }

    /**
     * @return the part of the component where the pixels are
     */
    private Rectangle pixelsArea() {
        if (background != null) {
            ScreenBackground area = look.background;
            return backgroundTransform()
                    .createTransformedShape(new Rectangle(area.x, area.y, area.width, area.height)).getBounds();
        }
        int scale = Math.max(1, Math.min(screen.getWidth() / image.getWidth(), screen.getHeight() / image.getHeight()));
        int width = image.getWidth() * scale;
        int height = image.getHeight() * scale;
        return new Rectangle((screen.getWidth() - width) / 2, (screen.getHeight() - height) / 2, width, height);
    }

    /**
     * @return index of the knob under the mouse; -1 if there is none
     */
    private int knobAt(Point point) {
        if (background == null || !screen.isEnabled()) {
            return -1;
        }
        AffineTransform transform = backgroundTransform();
        for (int i = 0; i < look.knobs.size(); i++) {
            PixelScreenLook.Knob knob = look.knobs.get(i);
            Point2D center = transform.transform(new Point(knob.x, knob.y), null);
            if (center.distance(point) < knob.radius * KNOB_REACH * transform.getScaleX()) {
                return i;
            }
        }
        return -1;
    }

    private final class Mouse extends MouseAdapter {
        private int dragged = -1;
        private int startY;
        private int startValue;
        private double wheelRest; // touchpads send less than one step

        @Override
        public void mouseMoved(MouseEvent e) {
            screen.setCursor(knobAt(e.getPoint()) < 0 ? null : Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        public void mousePressed(MouseEvent e) {
            screen.requestFocusInWindow();
            int knob = knobAt(e.getPoint());
            if (knob < 0 || !SwingUtilities.isLeftMouseButton(e)) {
                return;
            }
            int value = widget.getLook().knobs.get(knob).value;
            if (look.knobs.get(knob).isSwitch) {
                widget.userTurn(knob, PixelScreenLook.Knob.ON - value);
            } else {
                dragged = knob;
                startY = e.getY();
                startValue = value;
            }
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            if (dragged >= 0) {
                double change = (startY - e.getY()) * PixelScreenLook.Knob.ON / DRAG_PIXELS;
                widget.userTurn(dragged, startValue + (int) Math.round(change));
            }
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            if (SwingUtilities.isLeftMouseButton(e)) {
                dragged = -1;
            }
        }

        @Override
        public void mouseWheelMoved(MouseWheelEvent e) {
            int knob = knobAt(e.getPoint());
            if (knob >= 0 && !look.knobs.get(knob).isSwitch) {
                wheelRest -= WHEEL_STEP * e.getPreciseWheelRotation();
                int change = (int) wheelRest;
                wheelRest -= change;
                widget.userTurn(knob, widget.getLook().knobs.get(knob).value + change);
            } else if (screen.getParent() != null) {
                screen.getParent().dispatchEvent(SwingUtilities.convertMouseEvent(screen, e, screen.getParent()));
            }
        }
    }

    private final class Screen extends JComponent implements SwingDisplay.KeyTarget {

        @Override
        public boolean hasKeyListener() {
            return widget.hasKeyListener();
        }

        @Override
        public boolean keyChanged(net.emustudio.emulib.ui.KeyEvent event) {
            return widget.userKey(event);
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            int knob = knobAt(e.getPoint());
            return (knob < 0) ? getToolTipText() : Parts.text(look.knobs.get(knob).name);
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(background == null ? Color.BLACK : AROUND_BACKGROUND);
            g.fillRect(0, 0, getWidth(), getHeight());
            if (image == null) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                if (background == null) {
                    paintPixels(g2, pixelsArea());
                } else {
                    g2.transform(backgroundTransform());
                    paintBackground(g2);
                    ScreenBackground area = look.background;
                    paintPixels(g2, new Rectangle(area.x, area.y, area.width, area.height));
                }
            } finally {
                g2.dispose();
            }
        }

        private void paintPixels(Graphics2D g, Rectangle area) {
            AffineTransform transform = g.getTransform();
            boolean reduced = area.width * transform.getScaleX() < image.getWidth()
                    || area.height * transform.getScaleY() < image.getHeight();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, reduced
                    ? RenderingHints.VALUE_INTERPOLATION_BILINEAR : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(image, area.x, area.y, area.width, area.height, null);
        }

        private void paintBackground(Graphics2D g) {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Image picture = background.getImage();
            g.drawImage(picture, 0, 0, null);
            for (PixelScreenLook.Knob knob : look.knobs) {
                double degrees = degrees(knob);
                if (degrees != 0) {
                    Graphics2D face = (Graphics2D) g.create();
                    face.clip(circle(knob.x, knob.y, knob.radius));
                    face.rotate(Math.toRadians(degrees), knob.x, knob.y);
                    face.drawImage(picture, 0, 0, null);
                    face.dispose();
                }
            }
            g.setColor(LAMP_OFF);
            for (PixelScreenLook.Lamp lamp : look.lamps) {
                if (!lamp.on) {
                    g.fill(circle(lamp.x, lamp.y, lamp.radius));
                }
            }
        }

        private double degrees(PixelScreenLook.Knob knob) {
            if (knob.isSwitch) {
                return (knob.value == PixelScreenLook.Knob.ON) ? 0 : SWITCH_OFF_DEGREES;
            }
            return KNOB_DEGREES * (knob.value - PixelScreenLook.Knob.MIDDLE) / PixelScreenLook.Knob.ON;
        }

        private Shape circle(int x, int y, int radius) {
            return new Ellipse2D.Double(x - radius, y - radius, 2 * radius, 2 * radius);
        }
    }
}
