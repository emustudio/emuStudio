/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.ImageWidget;

import javax.swing.*;

final class ImageView extends SwingView<ImageWidget> {
    private final JLabel label = new JLabel();

    ImageView(ImageWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
    }

    @Override
    JComponent component() {
        return label;
    }

    @Override
    void update() {
        Icon icon = SwingIcons.load(widget.getImage());
        if (icon != label.getIcon()) {
            label.setIcon(icon);
        }
    }
}
