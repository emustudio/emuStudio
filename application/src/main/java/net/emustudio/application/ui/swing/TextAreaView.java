/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.TextAreaWidget;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.Document;

/**
 * Text area which follows added text, if the user sees the end of it.
 */
final class TextAreaView extends SwingView<TextAreaWidget> {
    private final JTextArea area = new JTextArea(8, 40);
    private final JScrollPane scroll = new JScrollPane(area);
    private TextAreaWidget.Update shown;

    TextAreaView(TextAreaWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        ((DefaultCaret) area.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        area.getDocument().addDocumentListener(new DocumentListener() {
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
        return scroll;
    }

    @Override
    JComponent styled() {
        return area;
    }

    @Override
    JComponent focused() {
        return area;
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    boolean fillsHeight() {
        return true;
    }

    @Override
    void update() {
        if (area.isEditable() != widget.isEditable()) {
            area.setEditable(widget.isEditable());
        }
        TextAreaWidget.Update update = widget.getUpdate(shown);
        shown = update;
        if (!update.isWhole() && update.getText().isEmpty()) {
            return;
        }
        JScrollBar bar = scroll.getVerticalScrollBar();
        boolean atEnd = bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 4;
        if (update.isWhole()) {
            area.setText(update.getText());
        } else {
            Document document = area.getDocument();
            try {
                document.insertString(document.getLength(), update.getText(), null);
            } catch (BadLocationException e) {
                throw new IllegalStateException(e);
            }
        }
        if (atEnd) {
            area.setCaretPosition(area.getDocument().getLength());
            SwingUtilities.invokeLater(() -> bar.setValue(bar.getMaximum()));
        }
    }

    private void edited() {
        if (!isUpdating()) {
            shown = widget.userEdited(area.getText());
        }
    }
}
