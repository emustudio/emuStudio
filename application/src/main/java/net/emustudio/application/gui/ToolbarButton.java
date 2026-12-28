/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import javax.swing.*;

import static javax.swing.Action.SHORT_DESCRIPTION;

public class ToolbarButton extends JButton {

    public ToolbarButton(Action action) {
        super(action);
        setHideActionText(true);
        setToolTipText(String.valueOf(action.getValue(SHORT_DESCRIPTION)));
        setFocusable(false);
    }

    /**
     * @param icon image resource, relative to the package of this class
     */
    public ToolbarButton(Action action, String icon, String tooltip) {
        this(action);
        setIcon(GuiAction.loadIcon(icon));
        setToolTipText(tooltip);
    }

    /**
     * @param icon image resource, relative to the package of this class
     */
    public ToolbarButton(Runnable action, String icon, String tooltip) {
        this(new GuiAction("", action), icon, tooltip);
    }
}
