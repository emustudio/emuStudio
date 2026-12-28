/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Lamp;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.net.URL;
import java.util.Objects;

/**
 * A lamp with a label.
 */
@ThreadSafe
public final class LampWidget extends AbstractWidget<Lamp> implements Lamp {
    private final String label;

    @GuardedBy("this")
    private boolean on;
    @GuardedBy("this")
    private URL offImage;
    @GuardedBy("this")
    private URL onImage;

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

    @Override
    public Lamp images(URL off, URL on) {
        Objects.requireNonNull(off);
        Objects.requireNonNull(on);
        synchronized (this) {
            offImage = off;
            onImage = on;
        }
        changed();
        return this;
    }

    /**
     * @return picture of the lamp in its current state; null if the view should draw it
     */
    public synchronized URL getImage() {
        return on ? onImage : offImage;
    }

    public String getLabel() {
        return label;
    }
}
