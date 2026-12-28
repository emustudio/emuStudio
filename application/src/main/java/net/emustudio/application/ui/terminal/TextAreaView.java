/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.TextBox;
import com.googlecode.lanterna.input.KeyStroke;
import net.emustudio.application.ui.TextAreaWidget;

/**
 * Text area which follows added text, if the user sees the end of it.
 */
class TextAreaView extends TerminalView<TextAreaWidget> {
    private static final String TAB = "    ";

    private final TextBox area = new TextBox(new TerminalSize(40, 8), "", TextBox.Style.MULTI_LINE);
    private final TextBox.TextChangeListener listener;
    private TextAreaWidget.Update shown;

    TextAreaView(TextAreaWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
        this.listener = (text, byUser) -> {
            if (byUser && !isUpdating()) {
                shown = widget.userEdited(text);
            }
        };
        area.setTextChangeListener(listener);
    }

    @Override
    Component component() {
        return area;
    }

    @Override
    boolean usesKey(KeyStroke key) {
        if (key.isCtrlDown() || key.isAltDown()) {
            return false;
        }
        switch (key.getKeyType()) {
            case Character:
            case Enter:
            case Backspace:
            case Delete:
                return !area.isReadOnly();
            case ArrowUp:
            case ArrowDown:
            case ArrowLeft:
            case ArrowRight:
            case PageUp:
            case PageDown:
            case Home:
            case End:
                return true;
            default:
                return false;
        }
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
        if (area.isReadOnly() == widget.isEditable()) {
            area.setReadOnly(!widget.isEditable());
        }
        TextAreaWidget.Update update = widget.getUpdate(shown);
        shown = update;
        if (!update.isWhole() && update.getText().isEmpty()) {
            return;
        }
        boolean atEnd = isAtEnd();
        // Every added line would tell the listener the whole text
        area.setTextChangeListener(null);
        try {
            String text = update.getText().replace("\r", "").replace("\t", TAB);
            if (update.isWhole()) {
                area.setText("");
            }
            append(text);
        } finally {
            area.setTextChangeListener(listener);
        }
        if (atEnd) {
            showEnd();
        }
    }

    private void append(String text) {
        String[] lines = text.split("\n", -1);
        int last = area.getLineCount() - 1;
        String lastLine = area.getLine(last);
        if (last == 0) {
            area.setText(lastLine + lines[0]);
        } else {
            area.removeLine(last);
            area.addLine(lastLine + lines[0]);
        }
        for (int i = 1; i < lines.length; i++) {
            area.addLine(lines[i]);
        }
    }

    private boolean isAtEnd() {
        if (!area.isReadOnly()) {
            return area.getCaretPosition().getRow() >= area.getLineCount() - 1;
        }
        int rows = Math.max(1, area.getSize().getRows());
        return area.getRenderer().getViewTopLeft().getRow() + rows >= area.getLineCount();
    }

    private void showEnd() {
        int last = area.getLineCount() - 1;
        if (!area.isReadOnly()) {
            area.setCaretPosition(last, area.getLine(last).length());
        } else {
            int rows = Math.max(1, area.getSize().getRows());
            area.getRenderer().setViewTopLeft(TerminalPosition.TOP_LEFT_CORNER.withRow(Math.max(0, last + 1 - rows)));
        }
    }
}
