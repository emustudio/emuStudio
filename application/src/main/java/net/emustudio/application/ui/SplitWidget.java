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
import net.emustudio.emulib.ui.Split;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * Two columns with a divider which the user can move.
 */
@ThreadSafe
public final class SplitWidget extends AbstractWidget<Split> implements Split {
    private final boolean sideBySide;
    private final PanelWidget first;
    private final PanelWidget second;

    @GuardedBy("this")
    private double ratio = 0.5;

    SplitWidget(AbstractWidget<?> parent, boolean sideBySide) {
        super(Objects.requireNonNull(parent));
        this.sideBySide = sideBySide;
        this.first = new PanelWidget(this, PanelWidget.Layout.COLUMN, 1);
        this.second = new PanelWidget(this, PanelWidget.Layout.COLUMN, 1);
    }

    @Override
    public Panel first() {
        return first;
    }

    @Override
    public Panel second() {
        return second;
    }

    @Override
    public Split ratio(double first) {
        if (!(first >= 0 && first <= 1)) {
            throw new IllegalArgumentException("The ratio must be between 0 and 1");
        }
        synchronized (this) {
            ratio = first;
        }
        changed();
        return this;
    }

    /**
     * Tells whether the panels are next to each other.
     *
     * @return true for a row, false for panels below each other
     */
    public boolean isSideBySide() {
        return sideBySide;
    }

    public PanelWidget getFirst() {
        return first;
    }

    public PanelWidget getSecond() {
        return second;
    }

    public synchronized double getRatio() {
        return ratio;
    }

    /**
     * The user moved the divider.
     *
     * @param ratio part of the space given to the first panel
     */
    public synchronized void userMoved(double ratio) {
        if (ratio >= 0 && ratio <= 1) {
            this.ratio = ratio;
        }
    }
}
