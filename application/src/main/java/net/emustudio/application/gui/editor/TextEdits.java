/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;

import javax.swing.text.BadLocationException;
import java.util.function.UnaryOperator;

/**
 * Text-only transformations, independent of compiler and filesystem services.
 */
final class TextEdits {
    private TextEdits() {
    }

    static void lines(RSyntaxTextArea pane, UnaryOperator<String> operation) {
        try {
            int selectedStart = pane.getSelectionStart();
            int selectedEnd = pane.getSelectionEnd();
            int start = 0;
            int end = pane.getDocument().getLength();
            if (selectedStart != selectedEnd) {
                start = pane.getLineStartOffset(pane.getLineOfOffset(selectedStart));
                end = Math.min(end, pane.getLineEndOffset(pane.getLineOfOffset(selectedEnd - 1)));
            }
            replace(pane, start, end, operation.apply(pane.getText(start, end - start)));
        } catch (BadLocationException e) {
            throw new IllegalArgumentException("Invalid selection", e);
        }
    }

    static void replace(RSyntaxTextArea pane, int start, int end, String text) {
        pane.beginAtomicEdit();
        try {
            pane.select(start, end);
            pane.replaceSelection(text);
            pane.select(start, start + text.length());
        } finally {
            pane.endAtomicEdit();
        }
    }
}
