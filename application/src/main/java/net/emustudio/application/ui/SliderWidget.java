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

import net.emustudio.emulib.ui.Slider;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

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
    public Slider onChange(IntConsumer action) {
        this.onChange = action;
        return this;
    }

    public String getLabel() {
        return label;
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
