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

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.NumberField;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;
import java.util.function.LongConsumer;
import java.util.function.LongFunction;

/**
 * A field with a whole number.
 */
@ThreadSafe
public final class NumberFieldWidget extends AbstractWidget<NumberField> implements NumberField {
    private final String label;
    private volatile LongFunction<String> format = Long::toString;
    private volatile LongConsumer onChange;

    @GuardedBy("this")
    private long value;
    @GuardedBy("this")
    private long min;
    @GuardedBy("this")
    private long max;

    NumberFieldWidget(AbstractWidget<?> parent, String label, long min, long max) {
        super(Objects.requireNonNull(parent));
        this.label = Objects.requireNonNull(label);
        checkRange(min, max);
        this.min = min;
        this.max = max;
        this.value = min;
    }

    @Override
    public NumberField value(long value) {
        synchronized (this) {
            if (value < min || value > max) {
                throw new IllegalArgumentException("The value " + value + " is out of range " + min + ".." + max);
            }
            this.value = value;
        }
        changed();
        return this;
    }

    @Override
    public synchronized long getValue() {
        return value;
    }

    @Override
    public NumberField range(long min, long max) {
        checkRange(min, max);
        synchronized (this) {
            this.min = min;
            this.max = max;
            this.value = Math.max(min, Math.min(max, value));
        }
        changed();
        return this;
    }

    @Override
    public NumberField format(LongFunction<String> format) {
        this.format = Objects.requireNonNull(format);
        changed();
        return this;
    }

    @Override
    public NumberField onChange(LongConsumer action) {
        this.onChange = action;
        return this;
    }

    public String getLabel() {
        return label;
    }

    public synchronized long getMin() {
        return min;
    }

    public synchronized long getMax() {
        return max;
    }

    /**
     * Returns the text of a value. Called on the UI thread.
     *
     * @param value value
     * @return text from the plugin's format
     */
    public String format(long value) {
        LongFunction<String> current = format;
        return Callbacks.get(getWindow(), () -> current.apply(value), Long.toString(value));
    }

    /**
     * Reads a number written by the user, in any format of {@link Numbers}.
     *
     * @param text text
     * @return value in the allowed range
     * @throws NumberFormatException if the text is not a number, or it is out of range
     */
    public long parse(String text) throws NumberFormatException {
        long parsed = Numbers.parseLong(text.trim());
        long lowest;
        long highest;
        synchronized (this) {
            lowest = min;
            highest = max;
        }
        if (parsed < lowest || parsed > highest) {
            throw new NumberFormatException("The number must be between " + format(lowest) + " and " + format(highest));
        }
        return parsed;
    }

    /**
     * The user confirmed a value.
     *
     * @param value new value; it is moved into the allowed range
     */
    public void userValue(long value) {
        long newValue;
        synchronized (this) {
            newValue = Math.max(min, Math.min(max, value));
            if (newValue == this.value) {
                return;
            }
            this.value = newValue;
        }
        LongConsumer action = onChange;
        if (action != null) {
            call(() -> action.accept(newValue));
        }
    }

    /**
     * The user moved the value by an arrow.
     *
     * @param delta how much to add
     */
    public void userStep(int delta) {
        long current = getValue();
        long next = current + delta;
        if ((delta > 0 && next < current) || (delta < 0 && next > current)) {
            next = (delta > 0) ? Long.MAX_VALUE : Long.MIN_VALUE;
        }
        userValue(next);
    }

    private static void checkRange(long min, long max) {
        if (min > max) {
            throw new IllegalArgumentException("The lowest number " + min + " is greater than the highest " + max);
        }
    }
}
