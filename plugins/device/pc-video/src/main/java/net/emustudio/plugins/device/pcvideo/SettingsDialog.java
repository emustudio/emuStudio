/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;

final class SettingsDialog extends DialogBase {
    private final GUI gui;
    private final PluginSettings settings;

    SettingsDialog(JFrame parent, GUI gui, PluginSettings settings) {
        super(parent, "IBM display adapter settings", true);
        this.gui = gui;
        this.settings = settings;
        buildContent();
    }

    @Override protected JComponent initializeComponents() {
        JComboBox<String> mode = new JComboBox<>(new String[]{"CGA", "MDA"});
        mode.setSelectedItem(settings.getString("display").orElse("CGA"));
        JTextField png = gui.textField(settings.getString("screenFileName").orElse(""), 26);
        JTextField text = gui.textField(settings.getString("screenTextFileName").orElse(""), 26);
        JPanel panel = gui.panel("insets dialog, fill", "[][grow]", "");
        panel.add(gui.label("Display adapter:"));
        panel.add(mode, "wrap");
        panel.add(gui.label("Automation PNG:"));
        panel.add(png, "growx, wrap");
        panel.add(gui.label("Automation text:"));
        panel.add(text, "growx, wrap");
        panel.add(gui.label("Reopen the computer to apply changes."), "span, wrap");
        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> {
            settings.set("display", (String) mode.getSelectedItem());
            settings.set("screenFileName", png.getText().trim());
            settings.set("screenTextFileName", text.getText().trim());
            dispose();
        });
        getRootPane().setDefaultButton(save);
        panel.add(save, "span, align right");
        return panel;
    }
}
