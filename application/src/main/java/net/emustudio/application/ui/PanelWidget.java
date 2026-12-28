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
