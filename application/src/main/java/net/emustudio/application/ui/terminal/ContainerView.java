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

import com.googlecode.lanterna.gui2.BasePane;
import com.googlecode.lanterna.gui2.Border;
import com.googlecode.lanterna.gui2.Borders;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.GridLayout;
import com.googlecode.lanterna.gui2.Interactable;
import com.googlecode.lanterna.gui2.LayoutData;
import com.googlecode.lanterna.gui2.Panel;
import net.emustudio.application.ui.AbstractContainer;
import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.PanelWidget;
import net.emustudio.application.ui.SectionWidget;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * A panel, a section or the content of a window.
 * <p>
 * The components are laid out by {@link GridLayout}. Labels of controls have their own grid column, so controls below
 * each other start at the same place. Hidden widgets take no space.
 */
class ContainerView extends TerminalView<AbstractContainer<?>> {
    private final Panel panel = new Panel();
    private final Panel section;
    private final PanelWidget.Layout kind;
    private final int columns;
    private List<TerminalView<?>> children = List.of();
    private List<Component> placed = List.of();
    private int placedColumns;
    private String shownTitle;

    ContainerView(AbstractContainer<?> container, TerminalScheduler scheduler) {
        super(container, scheduler);
        if (container instanceof PanelWidget) {
            PanelWidget panelWidget = (PanelWidget) container;
            this.kind = panelWidget.getLayout();
            this.columns = panelWidget.getColumns();
        } else {
            this.kind = PanelWidget.Layout.COLUMN;
            this.columns = 1;
        }
        if (container instanceof SectionWidget) {
            section = new Panel(margins(new GridLayout(1)));
        } else {
            section = null;
        }
    }

    @Override
    Component component() {
        return (section != null) ? section : panel;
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
        return children;
    }

    /**
     * Returns the panel with the components of the widgets inside.
     *
     * @return panel
     */
    Panel panel() {
        return panel;
    }

    @Override
    void update() {
        if (section != null) {
            String title = ((SectionWidget) widget).getTitle();
            if (!title.equals(shownTitle)) {
                shownTitle = title;
                section.removeAllComponents();
                Border border = Borders.singleLine(title);
                border.setComponent(panel);
                section.addComponent(border, GridLayout.createLayoutData(
                        GridLayout.Alignment.FILL, GridLayout.Alignment.FILL, true, true
                ));
            }
        }
        reconcile();
    }

    @Override
    void enabledChanged(boolean enabled) {
        children.forEach(TerminalView::refresh);
    }

    @Override
    void childVisibilityChanged() {
        place();
    }

    @Override
    void dispose() {
        super.dispose();
        children.forEach(TerminalView::dispose);
    }

    /**
     * Creates views of new widgets, disposes views of removed widgets and places the components.
     */
    private void reconcile() {
        Map<AbstractWidget<?>, TerminalView<?>> old = new IdentityHashMap<>();
        for (TerminalView<?> view : children) {
            old.put(view.widget, view);
        }
        List<TerminalView<?>> current = new ArrayList<>();
        List<TerminalView<?>> created = new ArrayList<>();
        for (AbstractWidget<?> child : widget.getChildren()) {
            TerminalView<?> view = old.remove(child);
            if (view == null) {
                view = Views.create(child, scheduler);
                created.add(view);
            }
            current.add(view);
        }
        old.values().forEach(TerminalView::dispose);
        children = List.copyOf(current);
        for (TerminalView<?> view : created) {
            view.start(this);
        }
        place();
    }

    private void place() {
        List<Component> components = new ArrayList<>();
        List<LayoutData> layout = new ArrayList<>();
        int cells = 0;
        for (TerminalView<?> view : children) {
            if (!view.isShownVisible()) {
                continue;
            }
            boolean grow = view.widget.isGrow();
            if (view.label() != null) {
                components.add(view.label());
                layout.add(GridLayout.createLayoutData(
                        GridLayout.Alignment.BEGINNING,
                        grow ? GridLayout.Alignment.BEGINNING : GridLayout.Alignment.CENTER,
                        false, false
                ));
            }
            int span = (view.label() == null && kind != PanelWidget.Layout.ROW) ? 2 : 1;
            components.add(view.component());
            if (kind == PanelWidget.Layout.ROW) {
                layout.add(GridLayout.createLayoutData(
                        grow ? GridLayout.Alignment.FILL : GridLayout.Alignment.BEGINNING,
                        (grow || view.fillsHeight()) ? GridLayout.Alignment.FILL : GridLayout.Alignment.CENTER,
                        grow, true, 1, 1
                ));
            } else {
                layout.add(GridLayout.createLayoutData(
                        (grow || view.fillsWidth()) ? GridLayout.Alignment.FILL : GridLayout.Alignment.BEGINNING,
                        grow ? GridLayout.Alignment.FILL : GridLayout.Alignment.CENTER,
                        true, grow, span, 1
                ));
            }
            cells += (view.label() != null) ? 2 : span;
        }

        int gridColumns;
        switch (kind) {
            case ROW:
                gridColumns = Math.max(1, cells);
                break;
            case GRID:
                gridColumns = 2 * columns;
                break;
            default:
                gridColumns = 2;
                break;
        }
        if (!sameComponents(components) || placedColumns != gridColumns) {
            BasePane pane = panel.getBasePane();
            Interactable focus = (pane == null) ? null : pane.getFocusedInteractable();
            panel.removeAllComponents();
            panel.setLayoutManager(margins(new GridLayout(gridColumns)));
            components.forEach(panel::addComponent);
            placed = List.copyOf(components);
            placedColumns = gridColumns;
            if (focus != null && focus.getBasePane() == pane && pane.getFocusedInteractable() == null) {
                pane.setFocusedInteractable(focus);
            }
        }
        for (int i = 0; i < components.size(); i++) {
            components.get(i).setLayoutData(layout.get(i));
        }
    }

    private boolean sameComponents(List<Component> components) {
        if (components.size() != placed.size()) {
            return false;
        }
        for (int i = 0; i < components.size(); i++) {
            if (components.get(i) != placed.get(i)) {
                return false;
            }
        }
        return true;
    }

    private static GridLayout margins(GridLayout layout) {
        return layout.setLeftMarginSize(0).setRightMarginSize(0).setHorizontalSpacing(1).setVerticalSpacing(0);
    }
}
