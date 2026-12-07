/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcserial;

import net.emustudio.emulib.application.settings.CannotUpdateSettingException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import java.io.IOException;
import java.util.List;

final class SettingsDialog extends DialogBase {
    private final GUI gui;
    private final Dialogs dialogs;
    private final PluginSettings settings;
    private final IOException failure;

    SettingsDialog(JFrame parent, GUI gui, Dialogs dialogs, PluginSettings settings, IOException failure) {
        super(parent, "PC Serial Port settings", false);
        this.gui = gui;
        this.dialogs = dialogs;
        this.settings = settings;
        this.failure = failure;
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog, fillx, wrap 3", "[][grow,fill][]", "");
        var enabled = new JCheckBox("Enabled", settings.getBoolean("enabled").orElse(true));
        var port = new JComboBox<>(new String[]{"COM1", "COM2"});
        port.setSelectedItem(settings.getString("port").orElse("COM1"));
        var mode = new JComboBox<>(new String[]{"TERMINAL", "FILES", "LOOPBACK"});
        mode.setSelectedItem(settings.getString("mode").orElse("TERMINAL"));
        panel.add(enabled, "span");
        panel.add(gui.label("Serial port"));
        panel.add(port, "span 2");
        panel.add(gui.label("Connection"));
        panel.add(mode, "span 2");
        var input = fileRow(panel, "Raw input file", "inputFileName", false);
        var output = fileRow(panel, "Raw output file", "outputFileName", true);
        if (failure != null) panel.add(gui.label("Serial file error: " + failure.getMessage()), "span, wrap");
        panel.add(gui.label("Settings take effect when the virtual computer is reopened."), "span, wrap");
        var cancel = gui.button("Cancel");
        cancel.addActionListener(event -> dispose());
        var save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> {
            try {
                settings.set("enabled", enabled.isSelected());
                settings.set("port", (String) port.getSelectedItem());
                settings.set("mode", (String) mode.getSelectedItem());
                settings.set("inputFileName", input.getText().trim());
                settings.set("outputFileName", output.getText().trim());
                dispose();
            } catch (CannotUpdateSettingException error) {
                dialogs.showError(error.getMessage(), getTitle());
            }
        });
        getRootPane().setDefaultButton(save);
        panel.add(cancel, "span, split 2, align right, gaptop 8");
        panel.add(save);
        return panel;
    }

    private JTextField fileRow(JPanel panel, String label, String key, boolean save) {
        JTextField value = gui.textField(settings.getString(key).orElse(""), 32);
        var browse = gui.button("Browse…");
        browse.addActionListener(event -> dialogs.chooseFile("Select " + label.toLowerCase(java.util.Locale.ROOT),
                "Select", null, save, List.of()).ifPresent(path -> value.setText(path.toString())));
        var fieldLabel = gui.label(label);
        fieldLabel.setLabelFor(value);
        panel.add(fieldLabel);
        panel.add(value);
        panel.add(browse);
        return value;
    }
}
