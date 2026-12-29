/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.GridLayout;

import java.util.List;

/**
 * Grid which keeps all its rows visible: it makes the highest components lower if they don't fit in the height.
 * <p>
 * Lanterna takes a line from every row in turn, so toolbars and buttons would disappear while tables, which can scroll,
 * would stay high.
 */
final class FittingGridLayout extends GridLayout {

    FittingGridLayout(int columns) {
        super(columns);
    }

    @Override
    public void doLayout(TerminalSize area, List<Component> components) {
        TerminalSize[] sizes = components.stream().map(Component::getPreferredSize).toArray(TerminalSize[]::new);
        int limit = 0;
        for (TerminalSize size : sizes) {
            limit = Math.max(limit, size.getRows());
        }
        while (limit > 1 && getPreferredSize(components).getRows() > area.getRows()) {
            limit--;
            for (int i = 0; i < sizes.length; i++) {
                if (sizes[i].getRows() > limit) {
                    components.get(i).setPreferredSize(sizes[i].withRows(limit));
                }
            }
        }
        layOutInside(area, components);
        for (int i = 0; i < sizes.length; i++) {
            if (sizes[i].getRows() > limit) {
                restore(components.get(i), sizes[i]);
            }
        }
    }

    /**
     * Lanterna gives a line to all growing rows in turn and doesn't stop when there are no more lines, so the last rows
     * can end below the area. Without the lines which can't be divided, all rows end inside.
     */
    private void layOutInside(TerminalSize area, List<Component> components) {
        int preferredRows = getPreferredSize(components).getRows();
        super.doLayout(area, components);
        for (int rows = area.getRows() - 1; rows >= preferredRows && isBelow(area, components); rows--) {
            super.doLayout(area.withRows(rows), components);
        }
    }

    private static boolean isBelow(TerminalSize area, List<Component> components) {
        return components.stream().anyMatch(component ->
                component.getPosition().getRow() + component.getSize().getRows() > area.getRows());
    }

    /**
     * A component with a fixed size gets it back; the others compute it from their content again.
     */
    private static void restore(Component component, TerminalSize size) {
        component.setPreferredSize(null);
        if (!component.getPreferredSize().equals(size)) {
            component.setPreferredSize(size);
        }
    }
}
