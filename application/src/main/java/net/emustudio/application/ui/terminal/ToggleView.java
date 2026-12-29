/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TerminalTextUtils;
import com.googlecode.lanterna.graphics.ThemeDefinition;
import com.googlecode.lanterna.gui2.CheckBox;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.TextGUIGraphics;
import com.googlecode.lanterna.input.KeyStroke;
import net.emustudio.application.ui.ToggleWidget;

/**
 * A check box. The text of a toggle with an icon is below the box, like in the Swing window.
 */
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
    boolean isCentered() {
        return isTextBelow();
    }

    private boolean isTextBelow() {
        return widget.isButton() && widget.getIcon(false) != null;
    }

    @Override
    void update() {
        if (isTextBelow() != (check.getRenderer() instanceof TextBelowRenderer)) {
            check.setRenderer(isTextBelow() ? new TextBelowRenderer() : null);
        }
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

    private static final class TextBelowRenderer extends CheckBox.CheckBoxRenderer {
        private static final int BOX_WIDTH = 3;

        @Override
        public TerminalPosition getCursorLocation(CheckBox component) {
            return new TerminalPosition(boxX(component) + 1, 0);
        }

        @Override
        public TerminalSize getPreferredSize(CheckBox component) {
            return new TerminalSize(width(component), 2);
        }

        @Override
        public void drawComponent(TextGUIGraphics graphics, CheckBox component) {
            ThemeDefinition theme = component.getThemeDefinition();
            graphics.applyThemeStyle(theme.getNormal());
            graphics.fill(' ');
            if (component.isFocused()) {
                graphics.applyThemeStyle(theme.getActive());
            }
            graphics.putString(boxX(component), 0, component.isChecked() ? "[x]" : "[ ]");
            String text = component.getLabel();
            graphics.putString((width(component) - TerminalTextUtils.getColumnWidth(text)) / 2, 1, text);
        }

        private static int boxX(CheckBox component) {
            return (width(component) - BOX_WIDTH) / 2;
        }

        private static int width(CheckBox component) {
            return Math.max(BOX_WIDTH, TerminalTextUtils.getColumnWidth(component.getLabel()));
        }
    }
}
