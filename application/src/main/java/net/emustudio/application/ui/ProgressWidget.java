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

import net.emustudio.emulib.ui.Progress;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * A bar which shows how much of a work is done.
 */
@ThreadSafe
public final class ProgressWidget extends AbstractWidget<Progress> implements Progress {
    private final String label;

    @GuardedBy("this")
    private double done;
    @GuardedBy("this")
    private boolean unknown;
    @GuardedBy("this")
    private String text;

    ProgressWidget(AbstractWidget<?> parent, String label) {
        super(Objects.requireNonNull(parent));
        this.label = Objects.requireNonNull(label);
    }

    @Override
    public Progress value(double done) {
        if (!(done >= 0 && done <= 1)) {
            throw new IllegalArgumentException("The part must be between 0 and 1");
        }
        synchronized (this) {
            this.done = done;
            this.unknown = false;
        }
        changed();
        return this;
    }

    @Override
    public Progress unknown() {
        synchronized (this) {
            this.unknown = true;
        }
        changed();
        return this;
    }

    @Override
    public Progress text(String text) {
        Objects.requireNonNull(text);
        synchronized (this) {
            this.text = text;
        }
        changed();
        return this;
    }

    public String getLabel() {
        return label;
    }

    public synchronized double getDone() {
        return done;
    }

    public synchronized boolean isUnknown() {
        return unknown;
    }

    /**
     * Returns the text shown with the bar.
     *
     * @return text; if the plugin did not set any, the percentage, or nothing while the progress is unknown
     */
    public synchronized String getText() {
        if (text != null) {
            return text;
        }
        return unknown ? "" : Math.round(done * 100) + " %";
    }
}
