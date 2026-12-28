/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.LabelWidget;

import javax.swing.*;

final class LabelView extends SwingView<LabelWidget> {
    private final JLabel label = new JLabel();

    LabelView(LabelWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
    }

    @Override
    JComponent component() {
        return label;
    }

    @Override
    boolean fillsWidth() {
        return widget.isCentered();
    }

    @Override
    void update() {
        label.setHorizontalAlignment(widget.isCentered() ? SwingConstants.CENTER : SwingConstants.LEADING);
        String text = Parts.text(widget.getText());
        if (!text.equals(label.getText())) {
            label.setText(text);
        }
    }
}
