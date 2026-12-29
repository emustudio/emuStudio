/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.Label;
import com.googlecode.lanterna.gui2.WindowBasedTextGUI;
import com.googlecode.lanterna.input.KeyStroke;
import net.emustudio.application.ui.ComboFieldWidget;
import net.emustudio.application.ui.ExtendedDialogs.Choice;
import net.emustudio.emulib.ui.Style;

import java.util.List;
import java.util.Set;

/**
 * A text field where the down arrow opens a list of the offered texts.
 */
class ComboFieldView extends TerminalView<ComboFieldWidget> {
    private static final int VISIBLE_ITEMS = 10;

    private final Label label;
    private final Field field = new Field(TextFieldView.DEFAULT_COLUMNS);

    ComboFieldView(ComboFieldWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
        this.label = widget.getLabel().isEmpty() ? null : new Label(widget.getLabel());
        field.setTextChangeListener((text, byUser) -> {
            if (byUser && !isUpdating()) {
                widget.userEdited(text);
            }
        });
    }

    @Override
    Component component() {
        return field;
    }

    @Override
    Label label() {
        return label;
    }

    @Override
    boolean usesKey(KeyStroke key) {
        return field.usesKey(key);
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    String hint() {
        String hint = super.hint();
        if (widget.getItems().isEmpty()) {
            return hint;
        }
        return hint.isEmpty() ? "Down offers values" : hint + " (Down offers values)";
    }

    @Override
    void update() {
        String text = widget.getText();
        if (!text.equals(field.getText())) {
            field.setText(text);
            field.setCaretPosition(text.length());
        }
        field.onStep(widget.getItems().isEmpty() ? null : step -> {
            if (step < 0) {
                scheduler.later(this::choose);
            }
        });
    }

    private void choose() {
        WindowBasedTextGUI gui = (WindowBasedTextGUI) field.getTextGUI();
        List<String> items = widget.getItems();
        if (gui == null || isDisposed() || items.isEmpty()) {
            return;
        }
        List<Choice<String>> choices = Choice.of(items, null, widget::format);
        Choice<String> chosen = new ChoiceDialog<>(
                widget.getLabel(), "", choices, Math.max(0, items.indexOf(widget.getText())), VISIBLE_ITEMS
        ).showDialog(gui);
        if (chosen != null && !isDisposed()) {
            widget.userEdited(chosen.getItem());
            refresh();
        }
    }

    @Override
    void applyStyle(Set<Style> style) {
        if (label != null) {
            LabelView.apply(label, style);
        }
    }
}
