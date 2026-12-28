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

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TerminalTextUtils;
import com.googlecode.lanterna.graphics.ThemeDefinition;
import com.googlecode.lanterna.gui2.Button;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.TextGUIGraphics;
import net.emustudio.application.ui.ButtonWidget;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import net.emustudio.emulib.ui.Key;

class ButtonView extends TerminalView<ButtonWidget> {
    private final Button button = new Button("");
    private boolean shortcutShown = true;

    ButtonView(ButtonWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
        button.setRenderer(new FittingRenderer());
        button.addListener(b -> {
            if (!isUpdating()) {
                widget.userPressed();
            }
        });
    }

    @Override
    Component component() {
        return button;
    }

    @Override
    boolean usesKey(KeyStroke key) {
        return isActivation(key);
    }

    @Override
    void update() {
        String text = shortcutShown ? withShortcut(widget.getText(), widget.getShortcut()) : widget.getText();
        if (!text.equals(button.getLabel())) {
            button.setLabel(text);
        }
    }

    @Override
    int shortcutWidth() {
        return shortcutWidth(widget.getShortcut());
    }

    @Override
    void showShortcut(boolean shown) {
        if (shortcutShown != shown) {
            shortcutShown = shown;
            invalidate();
        }
    }

    @Override
    String hint() {
        return shortcutShown ? super.hint() : hintWithShortcut(super.hint(), widget.getText(), widget.getShortcut());
    }

    static boolean isActivation(KeyStroke key) {
        boolean space = key.getKeyType() == KeyType.Character && key.getCharacter() == ' ';
        return (key.getKeyType() == KeyType.Enter || space) && !key.isCtrlDown() && !key.isAltDown();
    }

    static String withShortcut(String text, Key shortcut) {
        return (shortcut == null) ? text : text + " (" + shortcut + ")";
    }

    static String hintWithShortcut(String hint, String text, Key shortcut) {
        if (shortcut == null || hint.contains(shortcut.toString())) {
            return hint;
        }
        return withShortcut(hint.isEmpty() ? text : hint, shortcut);
    }

    static int shortcutWidth(Key shortcut) {
        return (shortcut == null) ? 0 : TerminalTextUtils.getColumnWidth(withShortcut("", shortcut));
    }

    /**
     * Draws the button as Lanterna does, but only as wide as its label; Lanterna makes buttons at least 8 columns wide.
     */
    private static final class FittingRenderer implements Button.ButtonRenderer {

        @Override
        public TerminalPosition getCursorLocation(Button button) {
            return button.getThemeDefinition().isCursorVisible() ? new TerminalPosition(1, 0) : null;
        }

        @Override
        public TerminalSize getPreferredSize(Button button) {
            return new TerminalSize(TerminalTextUtils.getColumnWidth(button.getLabel()) + 2, 1);
        }

        @Override
        public void drawComponent(TextGUIGraphics graphics, Button button) {
            ThemeDefinition theme = button.getThemeDefinition();
            boolean focused = button.isFocused();
            graphics.applyThemeStyle(focused ? theme.getActive() : theme.getInsensitive());
            graphics.fill(' ');
            graphics.setCharacter(0, 0, theme.getCharacter("LEFT_BORDER", '<'));
            graphics.setCharacter(graphics.getSize().getColumns() - 1, 0, theme.getCharacter("RIGHT_BORDER", '>'));
            String label = button.getLabel();
            if (label.isEmpty()) {
                return;
            }
            graphics.applyThemeStyle(focused ? theme.getActive() : theme.getPreLight());
            graphics.setCharacter(1, 0, label.charAt(0));
            graphics.applyThemeStyle(focused ? theme.getSelected() : theme.getNormal());
            graphics.putString(2, 0, label.substring(1));
        }
    }
}
