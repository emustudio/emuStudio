/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import javax.swing.*;

public class ToolbarToggleButton extends JToggleButton {

    /**
     * @param icon image resource, relative to the package of this class
     */
    public ToolbarToggleButton(Runnable action, String icon, String tooltip) {
        super(GuiAction.loadIcon(icon));
        setToolTipText(tooltip);
        setFocusable(false);
        addActionListener(e -> action.run());
    }
}
