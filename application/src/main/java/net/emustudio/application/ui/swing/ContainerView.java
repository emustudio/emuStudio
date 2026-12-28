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

import net.emustudio.application.ui.AbstractContainer;
import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.PanelWidget;
import net.emustudio.application.ui.SectionWidget;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * A panel, a section or the content of a window.
 * <p>
 * The components are laid out by {@link GridBagLayout}. Labels of controls have their own grid column, so controls
 * below each other start at the same place.
 */
class ContainerView extends SwingView<AbstractContainer<?>> {
    static final int GAP = 6;
    private static final int LABEL_GAP = 8;

    private final JPanel panel = new JPanel(new GridBagLayout());
    private final GridBagLayout layout = (GridBagLayout) panel.getLayout();
    private final JComponent filler = new JPanel();
    private final PanelWidget.Layout kind;
    private final int columns;
    private List<SwingView<?>> children = List.of();

    ContainerView(AbstractContainer<?> container, FrameScheduler scheduler) {
        super(container, scheduler);
        if (container instanceof PanelWidget) {
            PanelWidget panelWidget = (PanelWidget) container;
            this.kind = panelWidget.getLayout();
            this.columns = panelWidget.getColumns();
        } else {
            this.kind = PanelWidget.Layout.COLUMN;
            this.columns = 1;
        }
        filler.setOpaque(false);
        filler.setPreferredSize(new Dimension(0, 0));
        filler.setMinimumSize(new Dimension(0, 0));
        if (container instanceof SectionWidget) {
            panel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createTitledBorder(""), BorderFactory.createEmptyBorder(2, GAP, GAP, GAP)
            ));
        }
        panel.setOpaque(false);
    }

    @Override
    JComponent component() {
        return panel;
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    boolean fillsHeight() {
        return true;
    }

    /**
     * @return views of the widgets inside, in their order
     */
    List<SwingView<?>> getChildren() {
        return children;
    }

    @Override
    void update() {
        if (widget instanceof SectionWidget) {
            TitledBorder border = (TitledBorder) ((javax.swing.border.CompoundBorder) panel.getBorder()).getOutsideBorder();
            String title = ((SectionWidget) widget).getTitle();
            if (!title.equals(border.getTitle())) {
                border.setTitle(title);
                panel.repaint();
            }
        }
        if (reconcile()) {
            panel.revalidate();
            panel.repaint();
        }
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

    /**
     * Creates views of new widgets, disposes views of removed widgets and sets the place of each component.
     *
     * @return true if the layout could change
     */
    private boolean reconcile() {
        Map<AbstractWidget<?>, SwingView<?>> old = new IdentityHashMap<>();
        for (SwingView<?> view : children) {
            old.put(view.widget, view);
        }
        List<SwingView<?>> current = new ArrayList<>();
        List<SwingView<?>> created = new ArrayList<>();
        for (AbstractWidget<?> child : widget.getChildren()) {
            SwingView<?> view = old.remove(child);
            if (view == null) {
                view = Views.create(child, scheduler);
                created.add(view);
            }
            current.add(view);
        }
        for (SwingView<?> removed : old.values()) {
            panel.remove(removed.component());
            if (removed.label() != null) {
                panel.remove(removed.label());
            }
            removed.dispose();
        }
        children = List.copyOf(current);
        for (SwingView<?> view : created) {
            view.start(this);
        }
        place();
        return true;
    }

    private void place() {
        boolean grows = false;
        int row = 0;
        int column = 0;
        int index = 0;
        for (SwingView<?> view : children) {
            boolean grow = view.widget.isGrow() && view.widget.isVisible();
            grows |= grow;
            int x;
            int y;
            switch (kind) {
                case ROW:
                    x = column;
                    y = 0;
                    break;
                case GRID:
                    x = (index % columns) * 2;
                    y = index / columns;
                    break;
                default:
                    x = 0;
                    y = row;
                    break;
            }
            int controlX = x;
            if (view.label() != null) {
                GridBagConstraints c = constraints(x, y);
                c.insets = new Insets(top(y), 0, 0, LABEL_GAP);
                c.anchor = (kind == PanelWidget.Layout.ROW || !grow)
                        ? GridBagConstraints.LINE_START : GridBagConstraints.FIRST_LINE_START;
                put(view.label(), c);
                controlX = x + 1;
            }
            GridBagConstraints c = constraints(controlX, y);
            c.insets = new Insets(top(y), 0, 0, rightGap(index, controlX));
            if (view.label() == null && kind != PanelWidget.Layout.ROW) {
                c.gridwidth = 2;
            }
            c.anchor = GridBagConstraints.LINE_START;
            switch (kind) {
                case ROW:
                    c.weightx = grow ? 1 : 0;
                    c.weighty = 1;
                    c.fill = grow ? GridBagConstraints.BOTH
                            : (view.fillsHeight() ? GridBagConstraints.VERTICAL : GridBagConstraints.NONE);
                    break;
                default:
                    c.weightx = 1;
                    c.weighty = grow ? 1 : 0;
                    c.fill = grow ? GridBagConstraints.BOTH
                            : (view.fillsWidth() ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE);
                    break;
            }
            put(view.component(), c);
            column = controlX + 1;
            row++;
            index++;
        }

        GridBagConstraints c;
        if (kind == PanelWidget.Layout.ROW) {
            c = constraints(column, 0);
            c.weightx = grows ? 0 : 1;
        } else {
            int rows = (kind == PanelWidget.Layout.GRID) ? (index + columns - 1) / columns : row;
            c = constraints(0, rows);
            c.weighty = grows ? 0 : 1;
        }
        put(filler, c);
    }

    private int top(int y) {
        return (kind == PanelWidget.Layout.ROW || y == 0) ? 0 : GAP;
    }

    private int rightGap(int index, int x) {
        switch (kind) {
            case ROW:
                return (index == children.size() - 1) ? 0 : GAP;
            case GRID:
                return (x / 2 == columns - 1) ? 0 : 3 * GAP;
            default:
                return 0;
        }
    }

    private void put(Component component, GridBagConstraints c) {
        if (component.getParent() == panel) {
            layout.setConstraints(component, c);
        } else {
            panel.add(component, c);
        }
    }

    private static GridBagConstraints constraints(int x, int y) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = x;
        c.gridy = y;
        return c;
    }
}
