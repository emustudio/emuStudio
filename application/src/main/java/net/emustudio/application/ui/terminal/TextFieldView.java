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
        field.onEnter(widget::userEnter);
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
