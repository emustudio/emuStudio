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
    private URL offIcon;
    private URL onIcon;

    ToggleView(ToggleWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        button = widget.isButton() ? new JToggleButton() : new JCheckBox();
        if (widget.isInToolbar()) {
            button.setFocusable(false);
        } else if (widget.isButton()) {
            button.setHorizontalTextPosition(SwingConstants.CENTER);
            button.setVerticalTextPosition(SwingConstants.BOTTOM);
        }
        Parts.tileMargin(button, widget);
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
    int textIndent() {
        Icon box = UIManager.getIcon("CheckBox.icon");
        return (widget.isButton() || box == null)
                ? 0 : button.getInsets().left + box.getIconWidth() + button.getIconTextGap();
    }

    @Override
    void update() {
        if (widget.isButton()) {
            updateIcons();
        }
        String text = isIconOnly() ? "" : Parts.text(widget.getText());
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

    private void updateIcons() {
        URL newOffIcon = widget.getIcon(false);
        if (!Objects.equals(offIcon, newOffIcon)) {
            offIcon = newOffIcon;
            button.setIcon(SwingIcons.load(newOffIcon));
        }
        URL newOnIcon = widget.getIcon(true);
        if (!Objects.equals(onIcon, newOnIcon)) {
            onIcon = newOnIcon;
            button.setSelectedIcon(SwingIcons.load(newOnIcon));
        }
    }

    private boolean isIconOnly() {
        return offIcon != null && widget.isInToolbar();
    }

    @Override
    String tooltip(String tooltip) {
        String text = tooltip;
        if (isIconOnly()) {
            text = tooltip.isEmpty() ? widget.getText() : widget.getText() + "\n" + tooltip;
        }
        return Parts.withShortcut(text, shortcut);
    }
}
