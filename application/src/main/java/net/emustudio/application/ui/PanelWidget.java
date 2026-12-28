/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Panel;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.Immutable;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;
import java.util.OptionalInt;

/**
 * A container without a title: a row, a column or a grid.
 */
@ThreadSafe
public final class PanelWidget extends AbstractContainer<Panel> implements Panel {
    private final Layout layout;
    private final int columns;
    private final String label;

    @GuardedBy("this")
    private Colors colors;
    @GuardedBy("this")
    private int margin;
    @GuardedBy("this")
    private OptionalInt gap = OptionalInt.empty();

    PanelWidget(AbstractWidget<?> parent, Layout layout, int columns) {
        this(parent, layout, columns, "");
    }

    PanelWidget(AbstractWidget<?> parent, Layout layout, int columns, String label) {
        super(Objects.requireNonNull(parent));
        this.layout = Objects.requireNonNull(layout);
        this.columns = columns;
        this.label = Objects.requireNonNull(label);
    }

    @Override
    public Panel colors(int background, int text) {
        synchronized (this) {
            colors = new Colors(background, text);
        }
        changed();
        return this;
    }

    @Override
    public Panel margin(int pixels) {
        requireSpace(pixels);
        synchronized (this) {
            margin = pixels;
        }
        changed();
        return this;
    }

    @Override
    public Panel gap(int pixels) {
        requireSpace(pixels);
        synchronized (this) {
            gap = OptionalInt.of(pixels);
        }
        changed();
        return this;
    }

    private static void requireSpace(int pixels) {
        if (pixels < 0) {
            throw new IllegalArgumentException("The space must not be negative");
        }
    }

    /**
     * @return colors of the panel; null if it has the ones of the theme
     */
    public synchronized Colors getColors() {
        return colors;
    }

    public synchronized int getMargin() {
        return margin;
    }

    /**
     * @return space between the widgets; empty if the view should choose it
     */
    public synchronized OptionalInt getGap() {
        return gap;
    }

    /**
     * Returns the label before the panel.
     *
     * @return label; empty if there is none
     */
    public String getLabel() {
        return label;
    }

    public Layout getLayout() {
        return layout;
    }

    /**
     * Returns the number of widgets in a row of a grid or tiles.
     *
     * @return number of columns; 1 for other layouts
     */
    public int getColumns() {
        return columns;
    }

    /**
     * Colors of a panel which looks like a real device.
     */
    @Immutable
    public static final class Colors {
        public final int background;
        public final int text;

        private Colors(int background, int text) {
            this.background = background;
            this.text = text;
        }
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
        GRID,
        /**
         * Rows of a given number of widgets, which are all equally large.
         */
        TILES,
        /**
         * Below each other like in a column; the panel scrolls if they do not fit.
         */
        SCROLL,
        /**
         * One visible widget at a time; the panel has room for the largest one, also when it is hidden.
         */
        STACK
    }
}
