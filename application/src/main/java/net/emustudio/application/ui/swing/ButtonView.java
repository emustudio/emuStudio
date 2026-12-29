/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.ButtonWidget;
import net.emustudio.emulib.ui.Key;

import javax.swing.*;
import java.net.URL;
import java.util.Objects;

final class ButtonView extends SwingView<ButtonWidget> {
    private final JButton button = new JButton() {
        @Override
        public void addNotify() {
            super.addNotify();
            makeDefault();
        }
    };
    private Key shortcut;
    private URL icon;

    ButtonView(ButtonWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        Parts.onPress(button, widget);
        if (widget.isInToolbar()) {
            button.setFocusable(false);
        }
        Parts.tileMargin(button, widget);
    }

    @Override
    JComponent component() {
        return button;
    }

    @Override
    void update() {
        URL newIcon = widget.getIcon();
        if (!Objects.equals(icon, newIcon)) {
            icon = newIcon;
            button.setIcon(SwingIcons.load(newIcon));
        }
        String text = (icon != null && widget.isInToolbar()) ? "" : widget.getText();
        if (!text.equals(button.getText())) {
            button.setText(text);
        }
        if (button.isSelected() != widget.isPressed()) {
            button.setSelected(widget.isPressed());
        }
        Key newShortcut = widget.getShortcut();
        Parts.shortcut(button, shortcut, newShortcut);
        shortcut = newShortcut;
        makeDefault();
    }

    @Override
    void dispose() {
        super.dispose();
        Parts.release(button);
    }

    private void makeDefault() {
        if (!widget.isPrimary()) {
            return;
        }
        DockPane pane = DockPane.of(button);
        JRootPane root = button.getRootPane();
        if (pane != null) {
            pane.setDefaultButton(button);
        } else if (root != null && root.getDefaultButton() != button) {
            root.setDefaultButton(button);
        }
    }

    @Override
    String tooltip(String tooltip) {
        String text = tooltip;
        if (icon != null && widget.isInToolbar()) {
            text = tooltip.isEmpty() ? widget.getText() : widget.getText() + "\n" + tooltip;
        }
        return Parts.withShortcut(text, shortcut);
    }
}
