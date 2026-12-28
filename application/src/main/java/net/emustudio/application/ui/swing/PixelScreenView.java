/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.Background;
import net.emustudio.application.ui.PixelScreenWidget;
import net.emustudio.application.ui.PixelScreenWidget.Knob;
import net.emustudio.application.ui.PixelScreenWidget.Part;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.List;

/**
 * Screen of pixels. Without a background, the picture is enlarged by a whole number, so pixels keep the same size.
 * <p>
 * With a background, the pixels fill its area. Positions are then in pixels of the background.
 */
final class PixelScreenView extends SwingView<PixelScreenWidget> {
    private static final int PREFERRED_WIDTH = 512;
    private static final double TURN_DEGREES = 270;
    private static final double OFF_DEGREES = -70;
    private static final double KNOB_REACH = 1.5; // the rim around the turning part
    private static final double DRAG_PIXELS_PER_STEP = 1.5;
    private static final int WHEEL_STEPS = 5;
    private static final Color DARK_LAMP = new Color(0, 0, 0, 190);

    private final Screen screen = new Screen();
    private BufferedImage image;
    private BufferedImage enlarged; // reused by paintInBackground
    private long frame = -1;
    private boolean resized;
    private Background background;
    private BackgroundPicture picture; // null if there is only the screen
    private List<Knob> knobs = List.of();
    private List<Part> darkLamps = List.of();
    private int knobsState;

    PixelScreenView(PixelScreenWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        screen.setFocusable(true);
        screen.setOpaque(true);
        KnobMouse mouse = new KnobMouse();
        screen.addMouseListener(mouse);
        screen.addMouseMotionListener(mouse);
        screen.addMouseWheelListener(mouse);
        // Knobs have tooltips also if the screen has none
        ToolTipManager.sharedInstance().registerComponent(screen);
        screen.addFocusListener(new FocusAdapter() {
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
    void update() {
        resized = false;
        long newFrame = widget.read(frame, this::pixels);
        Background newBackground = widget.getBackground();
        if (newBackground != background) {
            background = newBackground;
            picture = BackgroundPicture.load(newBackground, widget.getWindow());
            resized = true;
        }
        if (resized) {
            setSizes();
            screen.revalidate();
            screen.repaint();
        }
        updateKnobs();
        if (newFrame != frame) {
            frame = newFrame;
            if (picture == null) {
                screen.repaint();
            } else {
                Rectangle area = new Rectangle(background.x, background.y, background.width, background.height);
                screen.repaint(picture.transform(screen).createTransformedShape(area).getBounds());
            }
        }
    }

    @Override
    void dispose() {
        super.dispose();
        widget.userFocusLost();
    }

    private void updateKnobs() {
        knobs = widget.getKnobs();
        darkLamps = widget.getDarkLamps();
        int newState = darkLamps.hashCode();
        for (Knob knob : knobs) {
            newState = 31 * newState + knob.getValue();
        }
        if (newState != knobsState) {
            knobsState = newState;
            screen.repaint();
        }
    }

    private void setSizes() {
        if (picture == null) {
            int scale = Math.max(1, Math.round((float) PREFERRED_WIDTH / image.getWidth()));
            screen.setPreferredSize(new Dimension(image.getWidth() * scale, image.getHeight() * scale));
            screen.setMinimumSize(new Dimension(image.getWidth(), image.getHeight()));
        } else {
            // Columns of the screen keep the same width
            int columnWidth = Math.max(1, Math.round((float) background.width / image.getWidth()));
            double scale = (double) columnWidth * image.getWidth() / background.width;
            screen.setPreferredSize(new Dimension(
                    (int) Math.round(picture.width * scale), (int) Math.round(picture.height * scale)));
            screen.setMinimumSize(new Dimension(picture.width / 2, picture.height / 2));
        }
    }

    private int[] pixels(int width, int height) {
        if (image == null || image.getWidth() != width || image.getHeight() != height) {
            image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            resized = true;
        }
        return ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    }

    /**
     * @return knob at a point of the component; null if there is none
     */
    private Knob knobAt(Point point) {
        if (picture == null) {
            return null;
        }
        AffineTransform transform = picture.transform(screen);
        double x = (point.x - transform.getTranslateX()) / transform.getScaleX();
        double y = (point.y - transform.getTranslateY()) / transform.getScaleY();
        for (Knob knob : knobs) {
            if (Point.distance(x, y, knob.x, knob.y) <= KNOB_REACH * knob.radius) {
                return knob;
            }
        }
        return null;
    }

    private final class KnobMouse extends MouseAdapter {
        private Knob dragged; // null if none
        private int pressedY;
        private int pressedValue;

        @Override
        public void mouseMoved(MouseEvent e) {
            screen.setCursor((knobAt(e.getPoint()) == null)
                    ? null : Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        public void mousePressed(MouseEvent e) {
            screen.requestFocusInWindow();
            Knob knob = SwingUtilities.isLeftMouseButton(e) ? knobAt(e.getPoint()) : null;
            if (knob == null) {
                return;
            }
            if (knob.isSwitch) {
                widget.userTurn(knob, (knob.getValue() == 0) ? Knob.AS_IN_PICTURE : 0);
            } else {
                dragged = knob;
                pressedY = e.getY();
                pressedValue = knob.getValue();
            }
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            if (dragged != null) {
                widget.userTurn(dragged, pressedValue + (int) Math.round((pressedY - e.getY()) / DRAG_PIXELS_PER_STEP));
            }
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            dragged = null;
        }

        @Override
        public void mouseWheelMoved(MouseWheelEvent e) {
            Knob knob = knobAt(e.getPoint());
            if (knob != null && !knob.isSwitch) {
                widget.userTurn(knob, knob.getValue() - (int) Math.round(WHEEL_STEPS * e.getPreciseWheelRotation()));
            } else {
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
            Knob knob = knobAt(e.getPoint());
            if (knob == null) {
                return super.getToolTipText(e);
            }
            return Parts.text(knob.isSwitch ? knob.name : knob.name + ": " + knob.getValue() + " %");
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setColor(picture == null ? Color.BLACK : UIManager.getColor("Panel.background"));
                g2.fillRect(0, 0, getWidth(), getHeight());
                if (picture != null) {
                    g2.transform(picture.transform(this));
                    picture.paint(g2);
                    paintKnobs(g2);
                    paintInBackground(g2);
                } else if (image != null) {
                    paintAlone(g2);
                }
            } finally {
                g2.dispose();
            }
        }

        private void paintAlone(Graphics2D g2) {
            int scale = Math.max(1, Math.min(getWidth() / image.getWidth(), getHeight() / image.getHeight()));
            int width = image.getWidth() * scale;
            int height = image.getHeight() * scale;
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g2.drawImage(image, (getWidth() - width) / 2, (getHeight() - height) / 2, width, height, null);
        }

        /**
         * Pixels do not fit the area by a whole number. So that they are sharp and look equally large, they are enlarged
         * by a whole number first, and the result is smoothly reduced.
         */
        private void paintInBackground(Graphics2D g2) {
            if (!g2.hitClip(background.x, background.y, background.width, background.height)) {
                return;
            }
            AffineTransform transform = g2.getTransform(); // includes the scale of the display
            int width = image.getWidth()
                    * Math.max(1, (int) Math.ceil(background.width * transform.getScaleX() / image.getWidth() - 0.01));
            int height = image.getHeight()
                    * Math.max(1, (int) Math.ceil(background.height * transform.getScaleY() / image.getHeight() - 0.01));
            if (enlarged == null || enlarged.getWidth() != width || enlarged.getHeight() != height) {
                enlarged = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            }
            Graphics2D large = enlarged.createGraphics();
            try {
                large.drawImage(image, 0, 0, width, height, null);
            } finally {
                large.dispose();
            }
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(enlarged, background.x, background.y, background.width, background.height, null);
        }

        private void paintKnobs(Graphics2D g2) {
            for (Knob knob : knobs) {
                int turned = knob.getValue() - Knob.AS_IN_PICTURE;
                if (turned != 0) {
                    Graphics2D face = (Graphics2D) g2.create();
                    try {
                        face.clip(circle(knob));
                        face.rotate(Math.toRadians(knob.isSwitch ? OFF_DEGREES : TURN_DEGREES * turned / 100),
                                knob.x, knob.y);
                        picture.paint(face);
                    } finally {
                        face.dispose();
                    }
                }
            }
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(DARK_LAMP);
            for (Part lamp : darkLamps) {
                g2.fill(circle(lamp));
            }
        }

        private Shape circle(Part part) {
            return new Ellipse2D.Double(part.x - part.radius, part.y - part.radius, 2 * part.radius, 2 * part.radius);
        }
    }
}
