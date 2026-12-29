/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.LampWidget;

import javax.swing.*;
import java.awt.*;

/**
 * Lamp in a picture. The picture shows it on, so it is darkened when it is off.
 */
final class PictureLampView extends SwingView<LampWidget> {
    private static final Color OFF = new Color(0, 0, 0, 190);

    private final PicturePlace place;
    private final JLabel lamp = new JLabel() {
        @Override
        protected void paintComponent(Graphics g) {
            if (place.isShown()) {
                paintLamp(g);
            }
        }

        @Override
        public boolean contains(int x, int y) {
            return getToolTipText() != null && super.contains(x, y); // the mouse can use what is below
        }
    };

    PictureLampView(LampWidget widget, PicturePlace place, FrameScheduler scheduler) {
        super(widget, scheduler);
        this.place = place;
    }

    @Override
    JComponent component() {
        return lamp;
    }

    @Override
    void update() {
        lamp.getAccessibleContext().setAccessibleName(widget.getLabel());
        lamp.repaint();
    }

    private void paintLamp(Graphics g) {
        ImageIcon image = SwingIcons.load(widget.getImage());
        if (image != null) {
            g.drawImage(image.getImage(), 0, 0, lamp.getWidth(), lamp.getHeight(), null);
        } else if (!widget.isOn()) {
            place.fill(g, lamp, OFF);
        }
    }
}
