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
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.Direction;
import com.googlecode.lanterna.gui2.EmptySpace;
import com.googlecode.lanterna.gui2.Interactable;
import com.googlecode.lanterna.gui2.Label;
import com.googlecode.lanterna.gui2.LayoutManager;
import com.googlecode.lanterna.gui2.LinearLayout;
import com.googlecode.lanterna.gui2.Panel;
import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.ToolbarWidget;

import java.util.ArrayList;
import java.util.List;

/**
 * A row of controls. Items are only added, never removed. If the controls don't fit, their labels leave out the
 * shortcuts; the hint of the focused control still tells it.
 */
class ToolbarView extends TerminalView<ToolbarWidget> {
    private final Panel panel = new Panel(new FittingLayout());
    private final List<TerminalView<?>> children = new ArrayList<>();
    private int items;
    private boolean shortcutsShown = true;

    ToolbarView(ToolbarWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
    }

    @Override
    Component component() {
        return panel;
    }

    @Override
    Interactable focused() {
        return null;
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    List<TerminalView<?>> children() {
        return List.copyOf(children);
    }

    @Override
    void update() {
        List<Object> current = widget.getItems();
        for (Object item : current.subList(Math.min(items, current.size()), current.size())) {
            if (item == ToolbarWidget.Gap.SEPARATOR) {
                panel.addComponent(new Label("┆"));
            } else if (item == ToolbarWidget.Gap.SPACE) {
                panel.addComponent(new EmptySpace(), LinearLayout.createLayoutData(
                        LinearLayout.Alignment.Fill, LinearLayout.GrowPolicy.CanGrow
                ));
            } else {
                TerminalView<?> view = Views.create((AbstractWidget<?>) item, scheduler);
                children.add(view);
                if (view.label() != null) {
                    panel.addComponent(view.label(), LinearLayout.createLayoutData(LinearLayout.Alignment.Center));
                }
                panel.addComponent(view.component(), LinearLayout.createLayoutData(LinearLayout.Alignment.Center));
                view.start(this);
            }
        }
        items = current.size();
    }

    @Override
    void enabledChanged(boolean enabled) {
        children.forEach(TerminalView::refresh);
    }

    @Override
    void dispose() {
        super.dispose();
        children.forEach(TerminalView::dispose);
    }

    private final class FittingLayout implements LayoutManager {
        private final LinearLayout layout = new LinearLayout(Direction.HORIZONTAL).setSpacing(1);

        @Override
        public TerminalSize getPreferredSize(List<Component> components) {
            return layout.getPreferredSize(components);
        }

        @Override
        public void doLayout(TerminalSize area, List<Component> components) {
            int hidden = 0;
            int shortcuts = 0;
            for (TerminalView<?> child : children) {
                shortcuts += child.shortcutWidth();
            }
            if (!shortcutsShown) {
                hidden = shortcuts;
            }
            int fullWidth = layout.getPreferredSize(components).getColumns() + hidden;
            boolean show = fullWidth <= area.getColumns();
            if (show != shortcutsShown) {
                shortcutsShown = show;
                children.forEach(child -> child.showShortcut(show));
            }
            layout.doLayout(area, components);
        }

        @Override
        public boolean hasChanged() {
            return layout.hasChanged();
        }
    }
}
