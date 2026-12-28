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

import net.emustudio.application.ui.LampWidget;
import net.emustudio.emulib.ui.Style;

import javax.swing.*;
import java.awt.*;
import java.util.Set;

import static net.emustudio.application.Constants.ERROR_COLOR;

final class LampView extends SwingView<LampWidget> {
    private static final Color ON = new Color(0x2E9E44);
    private static final Color OFF = new Color(0x4A4A4A);

    private final JLabel label = new JLabel();
    private final LampIcon icon = new LampIcon();

    LampView(LampWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        label.setIcon(icon);
        label.setIconTextGap(6);
    }

    @Override
    JComponent component() {
        return label;
    }

    @Override
    void update() {
        String text = Parts.text(widget.getLabel());
        if (!text.equals(label.getText())) {
            label.setText(text);
        }
        if (icon.on != widget.isOn()) {
            icon.on = widget.isOn();
            label.repaint();
        }
    }

    @Override
    void applyStyle(Set<Style> style) {
        boolean error = style.contains(Style.ERROR);
        if (icon.error != error) {
            icon.error = error;
            label.repaint();
        }
        super.applyStyle(error ? Set.of() : style);
    }

    private static final class LampIcon implements Icon {
        private boolean on;
        private boolean error;

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            int size = getIconWidth();
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color color = on ? (error ? ERROR_COLOR : ON) : OFF;
                if (!c.isEnabled()) {
                    color = new Color(color.getRed(), color.getGreen(), color.getBlue(), 90);
                }
                g2.setColor(color);
                g2.fillOval(x, y, size - 1, size - 1);
                g2.setColor(color.darker());
                g2.drawOval(x, y, size - 1, size - 1);
                if (on) {
                    g2.setColor(new Color(255, 255, 255, 110));
                    g2.fillOval(x + size / 4, y + size / 5, size / 3, size / 4);
                }
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return 12;
        }

        @Override
        public int getIconHeight() {
            return 12;
        }
    }
}
