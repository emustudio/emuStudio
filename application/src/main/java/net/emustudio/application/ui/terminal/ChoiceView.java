/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
            items.add(choice.isEnabled(item) ? choice.format(item) : choice.format(item) + " (not available)");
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
    @SuppressWarnings("unchecked")
    String hint() {
        ChoiceWidget<Object> choice = (ChoiceWidget<Object>) widget;
        String itemHint = choice.getSelected().map(choice::getItemTooltip).orElse("");
        return itemHint.isEmpty() ? super.hint() : itemHint;
    }

    @Override
    void applyStyle(Set<Style> style) {
        if (label != null) {
            LabelView.apply(label, style);
        }
    }
}
