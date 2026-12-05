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

    @Override
    protected JComponent initializeComponents() {
        JComboBox<String> mode = new JComboBox<>(new String[]{"CGA", "MDA"});
        mode.setSelectedItem(settings.getString("display").orElse("CGA"));
        JTextField png = gui.textField(settings.getString("screenFileName").orElse(""), 26);
        JTextField text = gui.textField(settings.getString("screenTextFileName").orElse(""), 26);
        JPanel panel = gui.panel("insets dialog, fillx, wrap 2", "[][grow]", "");
        panel.add(label("Display adapter", mode));
        panel.add(mode);
        JPanel output = gui.section("Automation output files", "insets dialog, fillx, wrap 2", "[][grow,fill]", "");
        output.add(label("Screenshot (PNG)", png));
        output.add(png);
        output.add(label("Screen text", text));
        output.add(text);
        output.add(gui.label("Leave a path empty to skip that output."), "span");
        panel.add(output, "span, growx, gaptop 8, wrap");
        panel.add(gui.label("Reopen the computer to apply changes."), "span, gaptop 8, wrap");
        JButton cancel = gui.button("Cancel");
        cancel.addActionListener(event -> dispose());
        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> {
            settings.set("display", (String) mode.getSelectedItem());
            settings.set("screenFileName", png.getText().trim());
            settings.set("screenTextFileName", text.getText().trim());
            dispose();
        });
        getRootPane().setDefaultButton(save);
        panel.add(cancel, "span, split 2, align right, gaptop 8");
        panel.add(save);
        return panel;
    }

    private JLabel label(String text, JComponent field) {
        JLabel label = gui.label(text);
        label.setLabelFor(field);
        return label;
    }
}
