/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;

final class SettingsDialog extends DialogBase {
    private final GUI gui;
    private final Dialogs dialogs;
    private final PluginSettings settings;

    SettingsDialog(JFrame parent, GUI gui, Dialogs dialogs, PluginSettings settings) {
        super(parent, "Intel 8087 settings", false);
        this.gui = gui;
        this.dialogs = dialogs;
        this.settings = settings;
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog, fillx, wrap 2", "[grow][]", "");
        JCheckBox enabled = new JCheckBox("Install Intel 8087", settings.getBoolean(DeviceImpl.ENABLED).orElse(true));
        panel.add(enabled, "span");
        panel.add(gui.label("Applies when you reopen the virtual computer."), "span");
        JButton cancel = gui.button("Cancel");
        cancel.addActionListener(event -> dispose());
        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> {
            try {
                settings.set(DeviceImpl.ENABLED, enabled.isSelected());
                dispose();
            } catch (RuntimeException error) {
                dialogs.showError(error.getMessage(), getTitle());
            }
        });
        getRootPane().setDefaultButton(save);
        panel.add(cancel, "align right, gaptop 8");
        panel.add(save, "gaptop 8");
        return panel;
    }
}
