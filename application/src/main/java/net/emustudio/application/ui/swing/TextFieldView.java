/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.TextFieldWidget;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.event.ActionListener;

final class TextFieldView extends SwingView<TextFieldWidget> {
    private static final int DEFAULT_COLUMNS = 20;

    private final JLabel label;
    private final JTextField field = new JTextField(DEFAULT_COLUMNS);
    private final ActionListener enter = e -> widget.userEnter();

    TextFieldView(TextFieldWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        this.label = widget.getLabel().isEmpty() ? null : new JLabel(Parts.text(widget.getLabel()));
        if (label != null) {
            label.setLabelFor(field);
        }
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                edited();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                edited();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
    }

    @Override
    JComponent component() {
        return field;
    }

    @Override
    JLabel label() {
        return label;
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
        }
        if (field.isEditable() != widget.isEditable()) {
            field.setEditable(widget.isEditable());
        }
        // A field with a listener takes Enter, so the main button of the window would not get it
        if (widget.hasEnterAction() != (field.getActionListeners().length > 0)) {
            if (widget.hasEnterAction()) {
                field.addActionListener(enter);
            } else {
                field.removeActionListener(enter);
            }
        }
        int columns = (widget.getLength() == 0) ? DEFAULT_COLUMNS : widget.getLength();
        if (field.getColumns() != columns) {
            field.setColumns(columns);
            field.revalidate();
        }
    }

    private void edited() {
        if (!isUpdating()) {
            widget.userEdited(field.getText());
        }
    }
}
