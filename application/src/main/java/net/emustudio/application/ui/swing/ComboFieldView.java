/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.ComboFieldWidget;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicComboBoxEditor;
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.util.List;

final class ComboFieldView extends SwingView<ComboFieldWidget> {
    private final JLabel label;
    private final JComboBox<String> combo = new JComboBox<>();
    private final JTextComponent editor;
    private List<String> items = List.of();

    ComboFieldView(ComboFieldWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        this.label = widget.getLabel().isEmpty() ? null : new JLabel(Parts.text(widget.getLabel()));
        if (label != null) {
            label.setLabelFor(combo);
        }
        combo.setEditable(true);
        combo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                          boolean focused) {
                return super.getListCellRendererComponent(
                        list, (value == null) ? "" : widget.format((String) value), index, selected, focused
                );
            }
        });
        combo.setEditor(new BasicComboBoxEditor()); // a new look and feel would replace its own editor
        editor = (JTextComponent) combo.getEditor().getEditorComponent();
        editor.getDocument().addDocumentListener(new DocumentListener() {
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
        return combo;
    }

    @Override
    JLabel label() {
        return label;
    }

    @Override
    JComponent focused() {
        return editor;
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    void update() {
        String text = widget.getText();
        List<String> newItems = widget.getItems();
        if (!newItems.equals(items)) {
            items = newItems;
            combo.setModel(new DefaultComboBoxModel<>(newItems.toArray(new String[0])));
            combo.setSelectedItem(text);
        }
        if (!text.equals(editor.getText())) {
            combo.setSelectedItem(text);
            editor.setText(text);
        }
    }

    private void edited() {
        if (!isUpdating()) {
            widget.userEdited(editor.getText());
        }
    }
}
