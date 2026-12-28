/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.Palette;
import net.emustudio.application.ui.LampWidget;
import net.emustudio.emulib.ui.Style;

import javax.swing.*;
import java.awt.*;
import java.net.URL;
import java.util.Set;

final class LampView extends SwingView<LampWidget> {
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
        URL image = widget.getImage();
        if (image != null) {
            label.setIcon(SwingIcons.load(image));
            label.setIconTextGap(0);
            label.setHorizontalAlignment(SwingConstants.CENTER);
            label.setHorizontalTextPosition(SwingConstants.CENTER);
            label.setVerticalTextPosition(SwingConstants.TOP);
        } else if (icon.on != widget.isOn()) {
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
                Palette palette = Palette.current();
                Color color = on ? (error ? palette.error : palette.lampOn) : palette.lampOff;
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
