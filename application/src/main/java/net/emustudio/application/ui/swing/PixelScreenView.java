/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.PixelScreenWidget;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

/**
 * Screen of pixels. The picture is enlarged by a whole number, so pixels keep the same size. If the screen has
 * a place in a picture, the pixels fill it and are scaled with the picture.
 */
final class PixelScreenView extends SwingView<PixelScreenWidget> {
    private static final int PREFERRED_WIDTH = 512;

    private final PicturePlace place; // null if the screen is not in a picture
    private final Screen screen = new Screen();
    private BufferedImage image;
    private long frame = -1;
    private boolean resized;
    private boolean inPicture; // the picture is shown

    PixelScreenView(PixelScreenWidget widget, PicturePlace place, FrameScheduler scheduler) {
        super(widget, scheduler);
        this.place = place;
        screen.setFocusable(true);
        screen.setOpaque(true);
        screen.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                screen.requestFocusInWindow();
            }
        });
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
    void update() {
        resized = false;
        long newFrame = widget.read(frame, this::pixels);
        boolean newInPicture = place != null && place.isShown();
        if (newInPicture != inPicture) {
            inPicture = newInPicture;
            screen.setOpaque(!inPicture);
            resized = true;
        }
        if (resized) {
            updateSize();
            screen.revalidate();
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

    private void updateSize() {
        int enlarged = Math.max(1, Math.round((float) PREFERRED_WIDTH / image.getWidth()));
        screen.setPreferredSize(new Dimension(image.getWidth() * enlarged, image.getHeight() * enlarged));
        screen.setMinimumSize(new Dimension(image.getWidth(), image.getHeight()));
    }

    /**
     * @return the part of the component where the pixels are
     */
    private Rectangle pixelsArea() {
        if (inPicture) {
            return place.transformFor(screen).createTransformedShape(place.areaBounds()).getBounds();
        }
        int scale = Math.max(1, Math.min(screen.getWidth() / image.getWidth(), screen.getHeight() / image.getHeight()));
        int width = image.getWidth() * scale;
        int height = image.getHeight() * scale;
        return new Rectangle((screen.getWidth() - width) / 2, (screen.getHeight() - height) / 2, width, height);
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
        protected void paintComponent(Graphics g) {
            if (!inPicture) {
                g.setColor(Color.BLACK);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
            if (image == null) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                if (inPicture) {
                    g2.transform(place.transformFor(this));
                    paintPixels(g2, place.areaBounds());
                } else {
                    paintPixels(g2, pixelsArea());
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
    }
}
