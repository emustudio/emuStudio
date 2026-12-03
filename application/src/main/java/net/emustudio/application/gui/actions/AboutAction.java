/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.actions;

import com.formdev.flatlaf.FlatLaf;
import net.emustudio.application.gui.dialogs.AboutDialog;
import net.emustudio.application.gui.framework.EmuStudioGui;

import javax.swing.*;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.Objects;

import static net.emustudio.application.gui.framework.EmuStudioGui.loadIcon;

public class AboutAction extends AbstractAction {
    private final JFrame parent;
    private final EmuStudioGui gui;

    public AboutAction(JFrame parent, EmuStudioGui gui) {
        super("About...", aboutIcon());
        this.parent = Objects.requireNonNull(parent);
        this.gui = Objects.requireNonNull(gui);
        putValue(MNEMONIC_KEY, KeyEvent.VK_A);
    }

    private static Icon aboutIcon() {
        Icon darkIcon = loadIcon("/net/emustudio/application/gui/icons/favicon.png");
        Icon lightIcon = loadIcon("/net/emustudio/application/gui/icons/favicon-light.png");
        return new Icon() {
            @Override
            public void paintIcon(Component component, Graphics graphics, int x, int y) {
                (FlatLaf.isLafDark() ? darkIcon : lightIcon).paintIcon(component, graphics, x, y);
            }

            @Override
            public int getIconWidth() {
                return darkIcon.getIconWidth();
            }

            @Override
            public int getIconHeight() {
                return darkIcon.getIconHeight();
            }
        };
    }

    @Override
    public void actionPerformed(ActionEvent actionEvent) {
        new AboutDialog(parent, gui).setVisible(true);
    }
}
