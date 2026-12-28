/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.NumberFieldWidget;
import net.emustudio.emulib.ui.Style;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.util.EnumSet;
import java.util.Set;

/**
 * A text field for numbers. The user confirms a number by Enter or by leaving the field, and moves it by the arrows.
 */
final class NumberFieldView extends SwingView<NumberFieldWidget> {
    private final JLabel label;
    private final JTextField field = new JTextField();
    private long shownValue;
    private String shownText = "";
    private String error;

    NumberFieldView(NumberFieldWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        this.label = widget.getLabel().isEmpty() ? null : new JLabel(Parts.text(widget.getLabel()));
        if (label != null) {
            label.setLabelFor(field);
        }
        field.setHorizontalAlignment(JTextField.TRAILING);
        field.addActionListener(e -> commit());
        field.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                if (!e.isTemporary()) {
                    commit();
                }
            }
        });
        bindStep(KeyEvent.VK_UP, "increment", 1);
        bindStep(KeyEvent.VK_DOWN, "decrement", -1);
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
    void update() {
        long value = widget.getValue();
        String text = widget.format(value);
        int columns = Math.max(6, Math.max(widget.format(widget.getMin()).length(), widget.format(widget.getMax()).length()) + 1);
        if (field.getColumns() != columns) {
            field.setColumns(columns);
            field.revalidate();
        }
        boolean userIsWriting = field.isFocusOwner() && !field.getText().equals(shownText);
        if (value != shownValue || !text.equals(shownText) || (!userIsWriting && error == null)) {
            show(value, text);
        }
    }

    @Override
    void applyStyle(Set<Style> style) {
        if (error == null) {
            super.applyStyle(style);
        } else {
            EnumSet<Style> withError = EnumSet.of(Style.ERROR);
            withError.addAll(style);
            super.applyStyle(withError);
        }
    }

    @Override
    String tooltip(String tooltip) {
        if (error == null) {
            return tooltip;
        }
        return tooltip.isEmpty() ? error : error + "\n" + tooltip;
    }

    private void commit() {
        if (isDisposed() || (error == null && field.getText().equals(shownText))) {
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
        }
    }

    private void bindStep(int keyCode, String name, int delta) {
        field.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(keyCode, 0), name);
        field.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                commit();
                if (error == null && field.isEditable()) {
                    widget.userStep(delta);
                    long value = widget.getValue();
                    show(value, widget.format(value));
                    refresh();
                }
            }
        });
    }
}
