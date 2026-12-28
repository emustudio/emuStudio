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
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.gui2.ComboBox;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.Label;
import com.googlecode.lanterna.input.KeyStroke;
import net.emustudio.application.ui.ChoiceWidget;
import net.emustudio.emulib.ui.Style;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

class ChoiceView extends TerminalView<ChoiceWidget<?>> {
    private final Label label;
    private final ComboBox<String> combo = new ComboBox<>();
    private List<String> shownItems = List.of();

    ChoiceView(ChoiceWidget<?> widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
        this.label = widget.getLabel().isEmpty() ? null : new Label(widget.getLabel());
        combo.setReadOnly(true);
        combo.addListener((selected, previous, byUser) -> {
            if (byUser && !isDisposed()) {
                widget.userSelected(selected);
            }
        });
    }

    @Override
    Component component() {
        return combo;
    }

    @Override
    Label label() {
        return label;
    }

    @Override
    boolean usesKey(KeyStroke key) {
        return ButtonView.isActivation(key);
    }

    @Override
    @SuppressWarnings("unchecked")
    void update() {
        ChoiceWidget<Object> choice = (ChoiceWidget<Object>) widget;
        List<String> items = new ArrayList<>();
        for (Object item : choice.getItems()) {
            items.add(choice.format(item));
        }
        if (!items.equals(shownItems)) {
            shownItems = List.copyOf(items);
            combo.clearItems();
            items.forEach(combo::addItem);
        }
        int selected = widget.getSelectedIndex();
        if (combo.getSelectedIndex() != selected && selected < items.size()) {
            combo.setSelectedIndex(selected);
        }
    }

    @Override
    void applyStyle(Set<Style> style) {
        if (label != null) {
            LabelView.apply(label, style);
        }
    }
}
