/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.ComponentWidget;

import javax.swing.*;
import java.awt.*;

/**
 * Shows a Swing component as it is. Only its size and visibility are given by the widget.
 */
final class ComponentView extends SwingView<ComponentWidget> {
    private final JPanel panel = new JPanel(new BorderLayout());

    ComponentView(ComponentWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        panel.setOpaque(false);
        panel.add(widget.getComponent());
    }

    @Override
    JComponent component() {
        return panel;
    }

    @Override
    JComponent focused() {
        return widget.getComponent();
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    boolean fillsHeight() {
        return true;
    }

    @Override
    void update() {
    }
}
