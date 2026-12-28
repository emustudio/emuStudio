/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
