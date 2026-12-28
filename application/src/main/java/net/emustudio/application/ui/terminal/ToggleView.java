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

import com.googlecode.lanterna.gui2.CheckBox;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.input.KeyStroke;
import net.emustudio.application.ui.ToggleWidget;

class ToggleView extends TerminalView<ToggleWidget> {
    private final Check check = new Check();
    private boolean shortcutShown = true;

    ToggleView(ToggleWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
    }

    @Override
    Component component() {
        return check;
    }

    @Override
    boolean usesKey(KeyStroke key) {
        return ButtonView.isActivation(key);
    }

    @Override
    int shortcutWidth() {
        return ButtonView.shortcutWidth(widget.getShortcut());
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
        return shortcutShown
                ? super.hint()
                : ButtonView.hintWithShortcut(super.hint(), widget.getText(), widget.getShortcut());
    }

    @Override
    void update() {
        String text = shortcutShown
                ? ButtonView.withShortcut(widget.getText(), widget.getShortcut())
                : widget.getText();
        if (!text.equals(check.getLabel())) {
            check.setLabel(text);
        }
        if (check.isChecked() != widget.isOn()) {
            check.setChecked(widget.isOn());
        }
    }

    /**
     * Listeners of a check box run later, so they cannot tell whether the user changed it.
     */
    private final class Check extends CheckBox {

        @Override
        public synchronized Result handleKeyStroke(KeyStroke keyStroke) {
            boolean before = isChecked();
            Result result = super.handleKeyStroke(keyStroke);
            if (isChecked() != before) {
                widget.userChanged(isChecked());
            }
            return result;
        }
    }
}
