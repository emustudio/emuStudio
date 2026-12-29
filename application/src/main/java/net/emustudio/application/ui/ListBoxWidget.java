/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Style;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
    private volatile Function<? super T, Set<Style>> itemStyle = item -> Set.of();
    private volatile Function<? super T, String> itemTooltip = item -> "";
    private volatile boolean openOnClick;
    private volatile boolean multiSelect;
    private volatile Consumer<? super T> onSelect;
    private volatile Consumer<? super T> onOpen;

    @GuardedBy("this")
    private List<T> items;
    @GuardedBy("this")
    private List<Integer> selected = List.of(); // indexes from the lowest one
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
            this.selected = selected.stream()
                    .map(index -> newItems.indexOf(this.items.get(index)))
                    .filter(index -> index >= 0)
                    .distinct()
                    .sorted()
                    .collect(Collectors.toUnmodifiableList());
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
    public ListBox<T> itemStyle(Function<? super T, Set<Style>> style) {
        this.itemStyle = Objects.requireNonNull(style);
        changed();
        return this;
    }

    @Override
    public ListBox<T> itemTooltip(Function<? super T, String> tooltip) {
        this.itemTooltip = Objects.requireNonNull(tooltip);
        changed();
        return this;
    }

    @Override
    public ListBox<T> openOnClick() {
        this.openOnClick = true;
        return this;
    }

    public boolean isOpenOnClick() {
        return openOnClick;
    }

    /**
     * Tells whether the user can open items.
     *
     * @return true if there is a callback
     */
    public boolean hasOpenAction() {
        return onOpen != null;
    }

    @Override
    public ListBox<T> select(T item) {
        synchronized (this) {
            int index = items.indexOf(item);
            if (index < 0) {
                throw new IllegalArgumentException("The item is not among the items: " + item);
            }
            selected = List.of(index);
            selections++;
        }
        changed();
        return this;
    }

    @Override
    public synchronized Optional<T> getSelected() {
        return selected.isEmpty() ? Optional.empty() : Optional.of(items.get(selected.get(0)));
    }

    @Override
    public ListBox<T> multiSelect() {
        this.multiSelect = true;
        changed();
        return this;
    }

    public boolean isMultiSelect() {
        return multiSelect;
    }

    @Override
    public synchronized List<T> getAllSelected() {
        return selected.stream().map(items::get).collect(Collectors.toUnmodifiableList());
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
     * @return index of the first selected item; -1 if nothing is selected
     */
    public synchronized int getSelectedIndex() {
        return selected.isEmpty() ? -1 : selected.get(0);
    }

    /**
     * @return indexes of selected items from the lowest one
     */
    public synchronized List<Integer> getSelectedIndexes() {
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

    public Set<Style> getItemStyle(T item) {
        Function<? super T, Set<Style>> current = itemStyle;
        return Callbacks.get(getWindow(), () -> current.apply(item), Set.of());
    }

    public String getItemTooltip(T item) {
        Function<? super T, String> current = itemTooltip;
        return Callbacks.get(getWindow(), () -> current.apply(item), "");
    }

    /**
     * The user selected items.
     *
     * @param indexes indexes of all selected items; nothing if the user cleared the selection
     */
    public void userSelected(int... indexes) {
        T item;
        synchronized (this) {
            int count = items.size();
            List<Integer> newSelected = IntStream.of(indexes)
                    .filter(index -> index >= 0 && index < count)
                    .sorted()
                    .boxed()
                    .collect(Collectors.toUnmodifiableList());
            if (newSelected.equals(selected)) {
                return;
            }
            selected = newSelected;
            if (selected.isEmpty()) {
                return;
            }
            item = items.get(selected.get(0));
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
