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

import net.emustudio.emulib.ui.ListBox;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * A list of items, which scrolls.
 *
 * @param <T> type of items
 */
@ThreadSafe
public final class ListBoxWidget<T> extends AbstractWidget<ListBox<T>> implements ListBox<T> {
    private volatile Function<? super T, String> format = String::valueOf;
    private volatile Consumer<? super T> onSelect;
    private volatile Consumer<? super T> onOpen;

    @GuardedBy("this")
    private List<T> items;
    @GuardedBy("this")
    private int selected = -1;
    @GuardedBy("this")
    private long selections;

    ListBoxWidget(AbstractWidget<?> parent, List<T> items) {
        super(Objects.requireNonNull(parent));
        this.items = List.copyOf(items);
    }

    @Override
    public ListBox<T> items(List<T> items) {
        List<T> newItems = List.copyOf(items);
        synchronized (this) {
            this.selected = (selected >= 0) ? newItems.indexOf(this.items.get(selected)) : -1;
            this.items = newItems;
        }
        changed();
        return this;
    }

    @Override
    public ListBox<T> format(Function<? super T, String> format) {
        this.format = Objects.requireNonNull(format);
        changed();
        return this;
    }

    @Override
    public ListBox<T> select(T item) {
        synchronized (this) {
            int index = items.indexOf(item);
            if (index < 0) {
                throw new IllegalArgumentException("The item is not among the items: " + item);
            }
            selected = index;
            selections++;
        }
        changed();
        return this;
    }

    @Override
    public synchronized Optional<T> getSelected() {
        return (selected >= 0) ? Optional.of(items.get(selected)) : Optional.empty();
    }

    @Override
    public ListBox<T> onSelect(Consumer<? super T> action) {
        this.onSelect = action;
        return this;
    }

    @Override
    public ListBox<T> onOpen(Consumer<? super T> action) {
        this.onOpen = action;
        return this;
    }

    public synchronized List<T> getItems() {
        return items;
    }

    /**
     * @return index of the selected item; -1 if nothing is selected
     */
    public synchronized int getSelectedIndex() {
        return selected;
    }

    /**
     * Counts selections made by the plugin; a view scrolls to the item when it changes.
     *
     * @return number of selections
     */
    public synchronized long getSelections() {
        return selections;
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
     * @param index index of the item; -1 if the user cleared the selection
     */
    public void userSelected(int index) {
        T item;
        synchronized (this) {
            if (index >= items.size() || index == selected) {
                return;
            }
            selected = Math.max(-1, index);
            if (selected < 0) {
                return;
            }
            item = items.get(selected);
        }
        Consumer<? super T> action = onSelect;
        if (action != null) {
            call(() -> action.accept(item));
        }
    }

    /**
     * The user opened an item, by a double click or Enter.
     *
     * @param index index of the item
     */
    public void userOpened(int index) {
        T item;
        synchronized (this) {
            if (index < 0 || index >= items.size()) {
                return;
            }
            item = items.get(index);
        }
        Consumer<? super T> action = onOpen;
        if (action != null) {
            call(() -> action.accept(item));
        }
    }
}
