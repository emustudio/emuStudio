/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.util.Objects;

/**
 * Action of a menu item or a button, which runs given code.
 */
public final class GuiAction extends AbstractAction {
    private final Runnable action;

    public GuiAction(String name, Runnable action) {
        super(name);
        this.action = Objects.requireNonNull(action);
    }

    /**
     * @param icon image resource, relative to the package of this class
     */
    public GuiAction(String name, String icon, Runnable action) {
        this(name, action);
        putValue(SMALL_ICON, loadIcon(icon));
    }

    public GuiAction tooltip(String tooltip) {
        putValue(SHORT_DESCRIPTION, tooltip);
        return this;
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

    static Icon loadIcon(String resource) {
        return new ImageIcon(Objects.requireNonNull(GuiAction.class.getResource(resource), resource));
    }
}
