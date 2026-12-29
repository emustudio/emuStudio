/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.SGR;
import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.gui2.TextGUIGraphics;
import net.emustudio.application.ui.TextScreenWidget;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.TextAttributes;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

/**
 * Characters of a text screen, drawn with their colors.
 */
class TextScreenView extends ScreenView<TextScreenWidget> {
    private final Map<TextAttributes, EnumSet<SGR>> effects = new HashMap<>();
    private TextScreenWidget.Snapshot snapshot;

    TextScreenView(TextScreenWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
    }

    @Override
    boolean keyChanged(KeyEvent event) {
        return widget.hasKeyListener() && widget.userKey(event);
    }

    @Override
    boolean hasKeyListener() {
        return widget.hasKeyListener();
    }

    @Override
    void focusChanged(boolean focused) {
        if (focused) {
            widget.userFocusGained();
        } else {
            widget.userFocusLost();
        }
    }

    @Override
    void update() {
        snapshot = widget.snapshot(snapshot);
        if (effects.size() > 1024) {
            effects.clear();
        }
        redraw();
    }

    @Override
    TerminalSize preferredSize() {
        TextScreenWidget.Snapshot shown = snapshot;
        return (shown == null) ? new TerminalSize(1, 1) : new TerminalSize(shown.getColumns(), shown.getRows());
    }

    @Override
    TerminalPosition cursor(TerminalSize size) {
        TextScreenWidget.Snapshot shown = snapshot;
        if (shown == null || !shown.isCursorVisible()) {
            return null;
        }
        return new TerminalPosition(shown.getCursorColumn(), shown.getCursorRow() - firstRow(shown, size.getRows()));
    }

    @Override
    void drawScreen(TextGUIGraphics graphics) {
        TextScreenWidget.Snapshot shown = snapshot;
        if (shown == null) {
            return;
        }
        int columns = Math.min(shown.getColumns(), graphics.getSize().getColumns());
        int rows = Math.min(shown.getRows(), graphics.getSize().getRows());
        int firstRow = firstRow(shown, rows);
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                TextAttributes attributes = shown.getAttributes(column, firstRow + row);
                graphics.setForegroundColor(color(attributes.getForeground()));
                graphics.setBackgroundColor(color(attributes.getBackground()));
                graphics.setModifiers(effects.computeIfAbsent(attributes, TerminalStyles::effects));
                char c = shown.getChar(column, firstRow + row);
                graphics.setCharacter(column, row, Character.isISOControl(c) ? ' ' : c);
            }
        }
    }

    /**
     * If the terminal is too low, the first rows are hidden when the cursor is under the last shown row.
     */
    private static int firstRow(TextScreenWidget.Snapshot shown, int rows) {
        return Math.max(0, Math.min(shown.getCursorRow() - rows + 1, shown.getRows() - rows));
    }
}
