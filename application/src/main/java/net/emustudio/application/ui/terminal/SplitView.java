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

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.gui2.AbstractComponent;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.ComponentRenderer;
import com.googlecode.lanterna.gui2.Interactable;
import com.googlecode.lanterna.gui2.LayoutManager;
import com.googlecode.lanterna.gui2.Panel;
import com.googlecode.lanterna.gui2.TextGUIGraphics;
import net.emustudio.application.ui.SplitWidget;

import java.util.List;

/**
 * Two panels with a line between them. The ratio is set by the plugin.
 */
class SplitView extends TerminalView<SplitWidget> {
    private final Panel panel = new Panel();
    private final ContainerView first;
    private final ContainerView second;
    private final boolean sideBySide;
    private double ratio = -1;

    SplitView(SplitWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
        this.sideBySide = widget.isSideBySide();
        this.first = new ContainerView(widget.getFirst(), scheduler);
        this.second = new ContainerView(widget.getSecond(), scheduler);
        panel.setLayoutManager(new Layout());
        panel.addComponent(first.component());
        panel.addComponent(new Line());
        panel.addComponent(second.component());
        first.start(this);
        second.start(this);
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
    boolean fillsHeight() {
        return true;
    }

    @Override
    List<TerminalView<?>> children() {
        return List.of(first, second);
    }

    @Override
    void update() {
        double newRatio = widget.getRatio();
        if (newRatio != ratio) {
            ratio = newRatio;
            panel.invalidate();
        }
    }

    @Override
    void enabledChanged(boolean enabled) {
        first.refresh();
        second.refresh();
    }

    @Override
    void dispose() {
        super.dispose();
        first.dispose();
        second.dispose();
    }

    private final class Layout implements LayoutManager {
        private boolean changed = true;

        @Override
        public TerminalSize getPreferredSize(List<Component> components) {
            TerminalSize a = components.get(0).getPreferredSize();
            TerminalSize b = components.get(2).getPreferredSize();
            if (sideBySide) {
                return new TerminalSize(a.getColumns() + 1 + b.getColumns(), Math.max(a.getRows(), b.getRows()));
            }
            return new TerminalSize(Math.max(a.getColumns(), b.getColumns()), a.getRows() + 1 + b.getRows());
        }

        @Override
        public void doLayout(TerminalSize area, List<Component> components) {
            changed = false;
            double share = (ratio < 0) ? 0.5 : ratio;
            if (sideBySide) {
                int a = Math.max(0, Math.min(area.getColumns() - 1, (int) Math.round((area.getColumns() - 1) * share)));
                place(components.get(0), 0, 0, a, area.getRows());
                place(components.get(1), a, 0, 1, area.getRows());
                place(components.get(2), a + 1, 0, Math.max(0, area.getColumns() - a - 1), area.getRows());
            } else {
                int a = Math.max(0, Math.min(area.getRows() - 1, (int) Math.round((area.getRows() - 1) * share)));
                place(components.get(0), 0, 0, area.getColumns(), a);
                place(components.get(1), 0, a, area.getColumns(), 1);
                place(components.get(2), 0, a + 1, area.getColumns(), Math.max(0, area.getRows() - a - 1));
            }
        }

        private void place(Component component, int x, int y, int columns, int rows) {
            component.setPosition(new TerminalPosition(x, y));
            component.setSize(new TerminalSize(Math.max(0, columns), Math.max(0, rows)));
        }

        @Override
        public boolean hasChanged() {
            return changed;
        }
    }

    private final class Line extends AbstractComponent<Line> {

        @Override
        protected ComponentRenderer<Line> createDefaultRenderer() {
            return new ComponentRenderer<>() {
                @Override
                public TerminalSize getPreferredSize(Line component) {
                    return new TerminalSize(1, 1);
                }

                @Override
                public void drawComponent(TextGUIGraphics graphics, Line component) {
                    graphics.applyThemeStyle(component.getThemeDefinition().getNormal());
                    graphics.fill(sideBySide ? '│' : '─');
                }
            };
        }
    }
}
