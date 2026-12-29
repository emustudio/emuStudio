/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import net.emustudio.application.ui.swing.SwingIcons;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.util.Objects;

/**
 * Action of a menu item, which runs given code.
 */
public final class GuiAction extends AbstractAction {
    private final Runnable action;

    public GuiAction(String name, Runnable action) {
        super(name);
        this.action = Objects.requireNonNull(action);
    }

    /**
     * @param icon file name of the picture
     */
    public GuiAction(String name, String icon, Runnable action) {
        this(name, action);
        putValue(SMALL_ICON, SwingIcons.load(GuiUtils.icon(icon)));
    }

    public GuiAction accelerator(int keyCode, int modifiers) {
        putValue(ACCELERATOR_KEY, KeyStroke.getKeyStroke(keyCode, modifiers));
        return this;
    }

    public GuiAction mnemonic(int keyCode) {
        putValue(MNEMONIC_KEY, keyCode);
        return this;
    }

    public void run() {
        action.run();
    }

    @Override
    public void actionPerformed(ActionEvent event) {
        run();
    }
}
