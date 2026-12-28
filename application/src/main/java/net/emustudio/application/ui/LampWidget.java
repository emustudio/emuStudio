/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Lamp;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * A lamp with a label.
 */
@ThreadSafe
public final class LampWidget extends AbstractWidget<Lamp> implements Lamp {
    private final String label;

    @GuardedBy("this")
    private boolean on;

    LampWidget(AbstractWidget<?> parent, String label) {
        super(Objects.requireNonNull(parent));
        this.label = Objects.requireNonNull(label);
    }

    @Override
    public Lamp on(boolean on) {
        synchronized (this) {
            if (this.on == on) {
                return this;
            }
            this.on = on;
        }
        changed();
        return this;
    }

    @Override
    public synchronized boolean isOn() {
        return on;
    }

    public String getLabel() {
        return label;
    }
}
