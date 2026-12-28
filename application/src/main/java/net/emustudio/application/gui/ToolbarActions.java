/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Toolbar;

import javax.swing.*;
import java.awt.event.ActionEvent;

/**
 * Adds buttons for Swing actions to a toolbar, so that a button and a menu item can share an action.
 */
public final class ToolbarActions {

    private ToolbarActions() {
    }

    /**
     * Adds a button which is enabled together with the action.
     *
     * @param toolbar toolbar
     * @param action  action
     * @param text    what the button does
     * @param icon    file name of the picture
     */
    public static void add(Toolbar toolbar, Action action, String text, String icon) {
        Button button = toolbar.button(text, () -> action.actionPerformed(new ActionEvent(
                action, ActionEvent.ACTION_PERFORMED, (String) action.getValue(Action.ACTION_COMMAND_KEY)
        ))).icon(Icons.icon(icon)).enabled(action.isEnabled());
        action.addPropertyChangeListener(e -> button.enabled(action.isEnabled()));
    }
}
