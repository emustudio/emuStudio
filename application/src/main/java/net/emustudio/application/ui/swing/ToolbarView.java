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
                if (!(view instanceof ButtonView || view instanceof ToggleView)) {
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
