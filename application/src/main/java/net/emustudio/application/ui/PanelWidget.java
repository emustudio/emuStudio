/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Panel;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * A container without a title: a row, a column or a grid.
 */
@ThreadSafe
public final class PanelWidget extends AbstractContainer<Panel> implements Panel {
    private final Layout layout;
    private final int columns;

    PanelWidget(AbstractWidget<?> parent, Layout layout, int columns) {
        super(Objects.requireNonNull(parent));
        this.layout = Objects.requireNonNull(layout);
        this.columns = columns;
    }

    public Layout getLayout() {
        return layout;
    }

    /**
     * Returns the number of widgets in a row of a grid.
     *
     * @return number of columns; 1 for other layouts
     */
    public int getColumns() {
        return columns;
    }

    /**
     * Placement of the widgets inside.
     */
    public enum Layout {
        /**
         * Next to each other.
         */
        ROW,
        /**
         * Below each other, with aligned labels.
         */
        COLUMN,
        /**
         * Rows of a given number of widgets.
         */
        GRID
    }
}
