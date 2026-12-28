/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.Container;
import com.googlecode.lanterna.gui2.Direction;
import com.googlecode.lanterna.gui2.Interactable;
import com.googlecode.lanterna.gui2.InteractableLookupMap;
import com.googlecode.lanterna.gui2.LayoutManager;
import com.googlecode.lanterna.gui2.Panel;
import com.googlecode.lanterna.gui2.ScrollBar;

import java.util.List;

/**
 * Shows a part of a higher component. It scrolls so that the focused component is visible.
 */
final class ScrollPanel extends Panel {
    static final int VISIBLE_ROWS = 15;

    private final Component content;
    private final ScrollBar scrollBar = new ScrollBar(Direction.VERTICAL);
    private int top;
    private int visibleRows;

    ScrollPanel(Component content) {
        this.content = content;
        setLayoutManager(new ScrollLayout());
        addComponent(content);
        addComponent(scrollBar);
    }

    /**
     * Returns the first visible row, if the focused component should be visible.
     */
    private int wantedTop() {
        int result = Math.max(0, Math.min(top, content.getSize().getRows() - visibleRows));
        Interactable focused = (getBasePane() == null) ? null : getBasePane().getFocusedInteractable();
        if (focused == null || !focused.hasParent(this)) {
            return result;
        }
        int row = rowInContent(focused);
        int end = row + Math.min(focused.getSize().getRows(), visibleRows);
        if (row < result) {
            return row;
        }
        return Math.max(result, end - visibleRows);
    }

    private int rowInContent(Component component) {
        int row = 0;
        for (Component c = component; c != null && c != content; c = c.getParent()) {
            row += c.getPosition().getRow();
        }
        return row;
    }

    /**
     * Components which are not visible now must not get the focus by arrows, because something else is at their place.
     */
    @Override
    public void updateLookupMap(InteractableLookupMap map) {
        addVisible((Container) content, map);
    }

    private void addVisible(Container container, InteractableLookupMap map) {
        for (Component child : container.getChildren()) {
            if (!child.isVisible()) {
                continue;
            }
            if (child instanceof Container) {
                addVisible((Container) child, map);
            } else if (child instanceof Interactable) {
                Interactable interactable = (Interactable) child;
                int row = rowInContent(child) - top;
                if (interactable.isEnabled() && interactable.isFocusable()
                        && row >= 0 && row + child.getSize().getRows() <= visibleRows) {
                    map.add(interactable);
                }
            }
        }
    }

    private final class ScrollLayout implements LayoutManager {

        @Override
        public TerminalSize getPreferredSize(List<Component> components) {
            TerminalSize size = content.getPreferredSize();
            return (size.getRows() <= VISIBLE_ROWS)
                    ? size
                    : new TerminalSize(size.getColumns() + 1, VISIBLE_ROWS);
        }

        @Override
        public void doLayout(TerminalSize area, List<Component> components) {
            int rows = content.getPreferredSize().getRows();
            visibleRows = area.getRows();
            boolean scrolls = rows > visibleRows && area.getColumns() > 1;
            int columns = area.getColumns() - (scrolls ? 1 : 0);
            content.setSize(new TerminalSize(columns, Math.max(rows, visibleRows)));
            top = wantedTop();
            content.setPosition(new TerminalPosition(0, -top));
            scrollBar.setPosition(new TerminalPosition(columns, 0));
            scrollBar.setSize(new TerminalSize(scrolls ? 1 : 0, visibleRows));
            scrollBar.setScrollMaximum(Math.max(rows, visibleRows));
            scrollBar.setViewSize(visibleRows);
            scrollBar.setScrollPosition(top);
        }

        @Override
        public boolean hasChanged() {
            return wantedTop() != top;
        }
    }
}
