/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Choice;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.net.URL;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Selection of one item from a few.
 *
 * @param <T> type of items
 */
@ThreadSafe
public final class ChoiceWidget<T> extends AbstractWidget<Choice<T>> implements Choice<T> {
    private final String label;
    private volatile Function<? super T, String> format = String::valueOf;
    private volatile Function<? super T, String> itemTooltip = item -> "";
    private volatile Predicate<? super T> itemEnabled = item -> true;
    private volatile Consumer<? super T> onChange;

    @GuardedBy("this")
    private List<T> items;
    @GuardedBy("this")
    private int selected;
    @GuardedBy("this")
    private URL icon;

    ChoiceWidget(AbstractWidget<?> parent, String label, List<T> items) {
        super(Objects.requireNonNull(parent));
        this.label = Objects.requireNonNull(label);
        this.items = List.copyOf(items);
        this.selected = this.items.isEmpty() ? -1 : 0;
    }

    @Override
    public Choice<T> items(List<T> items) {
        List<T> newItems = List.copyOf(items);
        T old = getSelected().orElse(null);
        int index = selectable(newItems, old);
        synchronized (this) {
            this.items = newItems;
            this.selected = index;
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
    public Choice<T> itemTooltip(Function<? super T, String> tooltip) {
        this.itemTooltip = Objects.requireNonNull(tooltip);
        changed();
        return this;
    }

    @Override
    public Choice<T> itemEnabled(Predicate<? super T> enabled) {
        this.itemEnabled = Objects.requireNonNull(enabled);
        return items(getItems());
    }

    /**
     * Tells whether the choice is in a toolbar.
     *
     * @return true in a toolbar
     */
    public boolean isInToolbar() {
        return getParent() instanceof ToolbarWidget;
    }

    /**
     * Finds the item to select: the wanted one, or the first which can be selected.
     */
    private int selectable(List<T> items, T wanted) {
        if (wanted != null && items.contains(wanted) && isEnabled(wanted)) {
            return items.indexOf(wanted);
        }
        for (int i = 0; i < items.size(); i++) {
            if (isEnabled(items.get(i))) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public Choice<T> select(T item) {
        boolean enabled = isEnabled(item);
        synchronized (this) {
            int index = items.indexOf(item);
            if (index < 0 || !enabled) {
                throw new IllegalArgumentException("The item cannot be selected: " + item);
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
    public Choice<T> icon(URL image) {
        synchronized (this) {
            this.icon = image;
        }
        changed();
        return this;
    }

    @Override
    public Choice<T> onChange(Consumer<? super T> action) {
        this.onChange = action;
        return this;
    }

    public String getLabel() {
        return label;
    }

    /**
     * @return icon shown in a toolbar; null for none
     */
    public synchronized URL getIcon() {
        return icon;
    }

    public synchronized List<T> getItems() {
        return items;
    }

    /**
     * @return index of the selected item; -1 if no item can be selected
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

    public String getItemTooltip(T item) {
        Function<? super T, String> current = itemTooltip;
        return Callbacks.get(getWindow(), () -> current.apply(item), "");
    }

    /**
     * Tells whether the user can select an item.
     *
     * @param item item
     * @return true if it can be selected
     */
    public boolean isEnabled(T item) {
        Predicate<? super T> current = itemEnabled;
        return Callbacks.get(getWindow(), () -> current.test(item), true);
    }

    /**
     * The user selected an item.
     *
     * @param index index of the item
     */
    public void userSelected(int index) {
        List<T> current = getItems();
        if (index < 0 || index >= current.size() || !isEnabled(current.get(index))) {
            changed(); // the view shows the old selection again
            return;
        }
        T item = current.get(index);
        synchronized (this) {
            if (items != current || index == selected) {
                return;
            }
            selected = index;
        }
        Consumer<? super T> action = onChange;
        if (action != null) {
            call(() -> action.accept(item));
        }
    }
}
