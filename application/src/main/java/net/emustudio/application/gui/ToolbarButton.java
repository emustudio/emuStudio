/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.util.Objects;
import java.util.function.Consumer;

import static javax.swing.Action.SHORT_DESCRIPTION;

public class ToolbarButton extends JButton {

    public ToolbarButton(Action action) {
        super(action);
        setHideActionText(true);
        setToolTipText(String.valueOf(action.getValue(SHORT_DESCRIPTION)));
        setFocusable(false);
    }

    public ToolbarButton(Action action, String iconResource, String tooltipText) {
        this(action);
        setIcon(new ImageIcon(Objects.requireNonNull(getClass().getResource(iconResource))));
        setToolTipText(tooltipText);
    }

    public ToolbarButton(Consumer<ActionEvent> action, String iconResource, String tooltipText) {
        this(new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                action.accept(event);
            }
        }, iconResource, tooltipText);
    }
}
