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
