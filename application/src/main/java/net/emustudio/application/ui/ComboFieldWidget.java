/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.ComboField;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * A field with one line of text, which also offers some texts.
 */
@ThreadSafe
public final class ComboFieldWidget extends AbstractWidget<ComboField> implements ComboField {
    private final String label;
    private volatile Function<String, String> format = Function.identity();
    private volatile Consumer<String> onChange;

    @GuardedBy("this")
    private List<String> items;
    @GuardedBy("this")
    private String text = "";

    ComboFieldWidget(AbstractWidget<?> parent, String label, List<String> items) {
        super(Objects.requireNonNull(parent));
        this.label = Objects.requireNonNull(label);
        this.items = List.copyOf(items);
    }

    @Override
    public ComboField items(List<String> items) {
        List<String> newItems = List.copyOf(items);
        synchronized (this) {
            this.items = newItems;
        }
        changed();
        return this;
    }

    @Override
    public ComboField format(Function<String, String> format) {
        this.format = Objects.requireNonNull(format);
        changed();
        return this;
    }

    @Override
    public ComboField text(String text) {
        Objects.requireNonNull(text);
        synchronized (this) {
            this.text = text;
        }
        changed();
        return this;
    }

    @Override
    public synchronized String getText() {
        return text;
    }

    @Override
    public ComboField onChange(Consumer<String> action) {
        this.onChange = action;
        return this;
    }

    public String getLabel() {
        return label;
    }

    public synchronized List<String> getItems() {
        return items;
    }

    /**
     * Returns what is shown for an offered text. Called on the UI thread.
     *
     * @param item offered text
     * @return text from the plugin's format
     */
    public String format(String item) {
        Function<String, String> current = format;
        return Callbacks.get(getWindow(), () -> current.apply(item), item);
    }

    /**
     * The user edited the text, or chose one of the offered ones.
     *
     * @param text new text
     */
    public void userEdited(String text) {
        synchronized (this) {
            if (this.text.equals(text)) {
                return;
            }
            this.text = text;
        }
        Consumer<String> action = onChange;
        if (action != null) {
            call(() -> action.accept(text));
        }
    }
}
