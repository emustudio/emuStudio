/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.ToolbarWidget;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;

final class ToolbarView extends SwingView<ToolbarWidget> {
    private final JToolBar toolbar = new JToolBar();
    private final List<SwingView<?>> children = new ArrayList<>();
    private int items;

    ToolbarView(ToolbarWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        toolbar.setFloatable(false);
        toolbar.setRollover(true);
        toolbar.setBorder(BorderFactory.createEmptyBorder());
        toolbar.setOpaque(false);
    }

    @Override
    JComponent component() {
        return toolbar;
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    void update() {
        List<Object> current = widget.getItems();
        if (current.size() == items) {
            return;
        }
        for (Object item : current.subList(items, current.size())) {
            if (item == ToolbarWidget.Gap.SEPARATOR) {
                toolbar.addSeparator();
            } else if (item == ToolbarWidget.Gap.SPACE) {
                toolbar.add(Box.createHorizontalGlue());
            } else {
                SwingView<?> view = Views.create((AbstractWidget<?>) item, scheduler);
                children.add(view);
                if (view.label() != null) {
                    toolbar.add(view.label());
                    toolbar.add(Box.createHorizontalStrut(4));
                }
                toolbar.add(view.component());
                view.start(this);
                // A label is never wider than its text, which can change
                if (!(view.component() instanceof AbstractButton || view.component() instanceof JLabel)) {
                    view.component().setMaximumSize(view.component().getPreferredSize());
                }
            }
        }
        items = current.size();
        toolbar.revalidate();
        toolbar.repaint();
    }

    @Override
    void enabledChanged() {
        children.forEach(SwingView::refresh);
    }

    @Override
    void dispose() {
        super.dispose();
        children.forEach(SwingView::dispose);
    }
}
