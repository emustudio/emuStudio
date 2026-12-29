/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Slider;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.net.URL;
import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * Selection of a value by moving a handle.
 */
@ThreadSafe
public final class SliderWidget extends AbstractWidget<Slider> implements Slider {
    private final String label;
    private final int min;
    private final int max;
    private volatile IntConsumer onChange;

    @GuardedBy("this")
    private int value;
    @GuardedBy("this")
    private URL icon;

    SliderWidget(AbstractWidget<?> parent, String label, int min, int max) {
        super(Objects.requireNonNull(parent));
        if (min > max) {
            throw new IllegalArgumentException("The lowest value " + min + " is greater than the highest " + max);
        }
        this.label = Objects.requireNonNull(label);
        this.min = min;
        this.max = max;
        this.value = min;
    }

    @Override
    public Slider value(int value) {
        if (value < min || value > max) {
            throw new IllegalArgumentException("The value " + value + " is out of range " + min + ".." + max);
        }
        synchronized (this) {
            this.value = value;
        }
        changed();
        return this;
    }

    @Override
    public synchronized int getValue() {
        return value;
    }

    @Override
    public Slider icon(URL image) {
        synchronized (this) {
            this.icon = image;
        }
        changed();
        return this;
    }

    @Override
    public Slider onChange(IntConsumer action) {
        this.onChange = action;
        return this;
    }

    public String getLabel() {
        return label;
    }

    /**
     * @return icon of the button which opens the slider; null for none
     */
    public synchronized URL getIcon() {
        return icon;
    }

    /**
     * Tells whether the slider is in a toolbar.
     *
     * @return true in a toolbar
     */
    public boolean isInToolbar() {
        return getParent() instanceof ToolbarWidget;
    }

    public int getMin() {
        return min;
    }

    public int getMax() {
        return max;
    }

    /**
     * The user moved the handle.
     *
     * @param value new value
     */
    public void userMoved(int value) {
        synchronized (this) {
            if (value < min || value > max || value == this.value) {
                return;
            }
            this.value = value;
        }
        IntConsumer action = onChange;
        if (action != null) {
            call(() -> action.accept(value));
        }
    }
}
