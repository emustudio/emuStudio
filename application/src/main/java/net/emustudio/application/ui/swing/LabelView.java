/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.LabelWidget;

import javax.swing.*;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.event.MouseEvent;

final class LabelView extends SwingView<LabelWidget> {
    private static final int SHORTENED_WIDTH = 30;

    private final JLabel label = new ShortenedLabel();

    LabelView(LabelWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
    }

    @Override
    JComponent component() {
        return label;
    }

    @Override
    boolean fillsWidth() {
        return widget.isCentered() || widget.isShortened();
    }

    @Override
    void update() {
        label.setHorizontalAlignment(widget.isCentered() ? SwingConstants.CENTER : SwingConstants.LEADING);
        String text = Parts.text(widget.getText());
        if (!text.equals(label.getText())) {
            label.setText(text);
        }
        if (widget.isShortened()) {
            ToolTipManager.sharedInstance().registerComponent(label);
        }
    }

    /**
     * If the widget is {@link LabelWidget#isShortened() shortened}, the label does not need the width of its text.
     */
    private final class ShortenedLabel extends JLabel {
        private final Shortener shortener = new Shortener();

        @Override
        public String getText() {
            return (shortener == null) ? super.getText() : shortener.text(super.getText()); // null in the super constructor
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (widget.isShortened()) {
                shortener.paint(this, () -> super.paintComponent(g));
            } else {
                super.paintComponent(g);
            }
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            if (widget.isShortened()) {
                size.width = Math.min(size.width, SHORTENED_WIDTH * getFontMetrics(getFont()).charWidth('0'));
            }
            return size;
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        public Dimension getMaximumSize() {
            return super.getPreferredSize(); // a toolbar gives the label more space if it has it
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            String tooltip = super.getToolTipText(e);
            return (tooltip == null && getWidth() < super.getPreferredSize().width) ? getText() : tooltip;
        }
    }
}
