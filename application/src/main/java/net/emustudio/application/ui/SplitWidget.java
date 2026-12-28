/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
