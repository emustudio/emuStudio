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

import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Toolbar;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A line of small controls.
 */
@ThreadSafe
public final class ToolbarWidget extends AbstractWidget<Toolbar> implements Toolbar {
    @GuardedBy("this")
    private final List<Object> items = new ArrayList<>();

    ToolbarWidget(AbstractWidget<?> parent) {
        super(Objects.requireNonNull(parent));
    }

    @Override
    public Button button(String text, Runnable action) {
        return add(new ButtonWidget(this, text, action));
    }

    @Override
    public Toggle toggle(String text) {
        ToggleWidget.requireText(text);
        return add(new ToggleWidget(this, text));
    }

    @Override
    public <T> Choice<T> choice(String label, List<T> items) {
        return add(new ChoiceWidget<>(this, label, items));
    }

    @Override
    public Label label(String text) {
        return add(new LabelWidget(this, text));
    }

    @Override
    public Toolbar separator() {
        add(Gap.SEPARATOR);
        return this;
    }

    @Override
    public Toolbar space() {
        add(Gap.SPACE);
        return this;
    }

    /**
     * Returns the items: widgets and {@link Gap gaps}.
     *
     * @return copy of the items, in order
     */
    public synchronized List<Object> getItems() {
        return List.copyOf(items);
    }

    private <T> T add(T item) {
        synchronized (this) {
            items.add(item);
        }
        changed();
        return item;
    }

    /**
     * A gap between controls.
     */
    public enum Gap {
        /**
         * A line.
         */
        SEPARATOR,
        /**
         * Free space, which moves the following controls to the end.
         */
        SPACE
    }
}
