/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Slider;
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
        return add(new ToggleWidget(this, text, true));
    }

    @Override
    public <T> Choice<T> choice(String label, List<T> items) {
        return add(new ChoiceWidget<>(this, label, items));
    }

    @Override
    public Slider slider(String text, int min, int max) {
        ToggleWidget.requireText(text);
        return add(new SliderWidget(this, text, min, max));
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
