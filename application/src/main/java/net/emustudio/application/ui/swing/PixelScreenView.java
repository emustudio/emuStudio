/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.PixelScreenWidget;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

/**
 * Screen of pixels. The picture is enlarged by a whole number, so pixels keep the same size.
 */
final class PixelScreenView extends SwingView<PixelScreenWidget> {
    private static final int PREFERRED_WIDTH = 512;

    private final Screen screen = new Screen();
    private BufferedImage image;
    private long frame = -1;
    private boolean resized;

    PixelScreenView(PixelScreenWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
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
        if (resized) {
            int scale = Math.max(1, Math.round((float) PREFERRED_WIDTH / image.getWidth()));
            screen.setPreferredSize(new Dimension(image.getWidth() * scale, image.getHeight() * scale));
            screen.setMinimumSize(new Dimension(image.getWidth(), image.getHeight()));
            screen.revalidate();
        }
        if (newFrame != frame) {
            frame = newFrame;
            screen.repaint();
        }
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
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, getWidth(), getHeight());
            BufferedImage picture = image;
            if (picture == null) {
                return;
            }
            int scale = Math.max(1, Math.min(getWidth() / picture.getWidth(), getHeight() / picture.getHeight()));
            int width = picture.getWidth() * scale;
            int height = picture.getHeight() * scale;
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g2.drawImage(picture, (getWidth() - width) / 2, (getHeight() - height) / 2, width, height, null);
            } finally {
                g2.dispose();
            }
        }
    }
}
