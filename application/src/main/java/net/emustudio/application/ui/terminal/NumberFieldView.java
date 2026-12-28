/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.gui2.BasePane;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.Label;
import com.googlecode.lanterna.input.KeyStroke;
import net.emustudio.application.ui.NumberFieldWidget;
import net.emustudio.emulib.ui.Style;

import java.util.EnumSet;
import java.util.Set;

/**
 * A text field for numbers. The user confirms a number by Enter or by leaving the field, and moves it by the arrows.
 * A wrong number is told by the hint line.
 */
class NumberFieldView extends TerminalView<NumberFieldWidget> {
    private final Label label;
    private final Field field = new Field(6);
    private long shownValue;
    private String shownText = "";
    private String error;

    NumberFieldView(NumberFieldWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
        this.label = widget.getLabel().isEmpty() ? null : new Label(widget.getLabel());
        field.onEnter(this::commit);
        field.onLeave(this::commit);
        field.onStep(delta -> {
            commit();
            if (error == null) {
                widget.userStep(delta);
                long value = widget.getValue();
                show(value, widget.format(value));
                refresh();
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
    void update() {
        long value = widget.getValue();
        String text = widget.format(value);
        field.setColumns(Math.max(6, Math.max(widget.format(widget.getMin()).length(), widget.format(widget.getMax()).length()) + 1));
        boolean userIsWriting = isFocused() && !field.getText().equals(shownText);
        if (value != shownValue || !text.equals(shownText) || (!userIsWriting && error == null)) {
            show(value, text);
        }
    }

    @Override
    void applyStyle(Set<Style> style) {
        if (label == null) {
            return;
        }
        if (error == null) {
            LabelView.apply(label, style);
        } else {
            EnumSet<Style> withError = EnumSet.of(Style.ERROR);
            withError.addAll(style);
            LabelView.apply(label, withError);
        }
    }

    @Override
    String hint() {
        String tooltip = super.hint();
        if (error == null) {
            return tooltip;
        }
        return tooltip.isEmpty() ? error : error + " - " + tooltip;
    }

    private boolean isFocused() {
        BasePane pane = field.getBasePane();
        return pane != null && pane.getFocusedInteractable() == field;
    }

    private void commit() {
        if (isDisposed() || isUpdating() || (error == null && field.getText().equals(shownText))) {
            return;
        }
        try {
            widget.userValue(widget.parse(field.getText()));
            long value = widget.getValue();
            show(value, widget.format(value));
        } catch (NumberFormatException e) {
            error = (e.getMessage() == null) ? "Not a number" : e.getMessage();
        }
        refresh();
    }

    private void show(long value, String text) {
        shownValue = value;
        shownText = text;
        error = null;
        if (!text.equals(field.getText())) {
            field.setText(text);
            field.setCaretPosition(text.length());
        }
    }
}
