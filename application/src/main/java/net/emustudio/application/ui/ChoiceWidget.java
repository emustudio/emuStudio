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

import net.emustudio.emulib.ui.Choice;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Selection of one item from a few.
 *
 * @param <T> type of items
 */
@ThreadSafe
public final class ChoiceWidget<T> extends AbstractWidget<Choice<T>> implements Choice<T> {
    private final String label;
    private volatile Function<? super T, String> format = String::valueOf;
    private volatile Consumer<? super T> onChange;

    @GuardedBy("this")
    private List<T> items;
    @GuardedBy("this")
    private int selected;

    ChoiceWidget(AbstractWidget<?> parent, String label, List<T> items) {
        super(Objects.requireNonNull(parent));
        this.label = Objects.requireNonNull(label);
        this.items = List.copyOf(items);
        this.selected = this.items.isEmpty() ? -1 : 0;
    }

    @Override
    public Choice<T> items(List<T> items) {
        List<T> newItems = List.copyOf(items);
        synchronized (this) {
            int index = (selected >= 0) ? newItems.indexOf(this.items.get(selected)) : -1;
            this.items = newItems;
            this.selected = (index >= 0 || newItems.isEmpty()) ? index : 0;
        }
        changed();
        return this;
    }

    @Override
    public Choice<T> format(Function<? super T, String> format) {
        this.format = Objects.requireNonNull(format);
        changed();
        return this;
    }

    @Override
    public Choice<T> select(T item) {
        synchronized (this) {
            int index = items.indexOf(item);
            if (index < 0) {
                throw new IllegalArgumentException("The item is not among the items: " + item);
            }
            selected = index;
        }
        changed();
        return this;
    }

    @Override
    public synchronized Optional<T> getSelected() {
        return (selected >= 0) ? Optional.of(items.get(selected)) : Optional.empty();
    }

    @Override
    public Choice<T> onChange(Consumer<? super T> action) {
        this.onChange = action;
        return this;
    }

    public String getLabel() {
        return label;
    }

    public synchronized List<T> getItems() {
        return items;
    }

    /**
     * @return index of the selected item; -1 if there are no items
     */
    public synchronized int getSelectedIndex() {
        return selected;
    }

    /**
     * Returns the text of an item. Called on the UI thread.
     *
     * @param item item
     * @return text from the plugin's format
     */
    public String format(T item) {
        Function<? super T, String> current = format;
        return Callbacks.get(getWindow(), () -> current.apply(item), String.valueOf(item));
    }

    /**
     * The user selected an item.
     *
     * @param index index of the item
     */
    public void userSelected(int index) {
        T item;
        synchronized (this) {
            if (index < 0 || index >= items.size() || index == selected) {
                return;
            }
            selected = index;
            item = items.get(index);
        }
        Consumer<? super T> action = onChange;
        if (action != null) {
            call(() -> action.accept(item));
        }
    }
}
