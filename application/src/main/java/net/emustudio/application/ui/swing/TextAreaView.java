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
