/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.Label;
import com.googlecode.lanterna.input.KeyStroke;
import net.emustudio.application.ui.TextFieldWidget;
import net.emustudio.emulib.ui.Style;

import java.util.Set;

class TextFieldView extends TerminalView<TextFieldWidget> {
    static final int DEFAULT_COLUMNS = 20;

    private final Label label;
    private final Field field = new Field(DEFAULT_COLUMNS);

    TextFieldView(TextFieldWidget widget, TerminalScheduler scheduler) {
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
        return widget.getLength() == 0;
    }

    @Override
    void update() {
        field.onEnter(widget.hasEnterAction() ? widget::userEnter : null);
        String text = widget.getText();
        if (!text.equals(field.getText())) {
            field.setText(text);
            field.setCaretPosition(text.length());
        }
        if (field.isReadOnly() == widget.isEditable()) {
            field.setReadOnly(!widget.isEditable());
        }
        field.setColumns((widget.getLength() == 0) ? DEFAULT_COLUMNS : widget.getLength() + 1);
    }

    @Override
    void applyStyle(Set<Style> style) {
        if (label != null) {
            LabelView.apply(label, style);
        }
    }
}
