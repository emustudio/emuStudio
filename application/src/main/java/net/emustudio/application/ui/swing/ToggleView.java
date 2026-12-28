/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.ToggleWidget;
import net.emustudio.emulib.ui.Key;

import javax.swing.*;
import java.net.URL;
import java.util.Objects;

final class ToggleView extends SwingView<ToggleWidget> {
    private final AbstractButton button;
    private Key shortcut;
    private URL icon;

    ToggleView(ToggleWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        if (widget.isInToolbar()) {
            button = new JToggleButton();
            button.setFocusable(false);
        } else {
            button = new JCheckBox();
        }
        button.addItemListener(e -> {
            if (!isUpdating()) {
                widget.userChanged(button.isSelected());
            }
        });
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
            if (widget.isInToolbar()) {
                button.setIcon(Parts.icon(newIcon));
            }
        }
        String text = (icon != null && widget.isInToolbar()) ? "" : widget.getText();
        if (!text.equals(button.getText())) {
            button.setText(text);
        }
        if (button.isSelected() != widget.isOn()) {
            button.setSelected(widget.isOn());
        }
        Key newShortcut = widget.getShortcut();
        Parts.shortcut(button, shortcut, newShortcut);
        shortcut = newShortcut;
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
