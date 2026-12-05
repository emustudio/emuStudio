/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import java.util.List;

final class SettingsDialog extends DialogBase {
    private final GUI gui;
    private final Dialogs dialogs;
    private final PluginSettings settings;

    SettingsDialog(JFrame parent, GUI gui, Dialogs dialogs, PluginSettings settings) {
        super(parent, "PC Display settings", false);
        this.gui = gui;
        this.dialogs = dialogs;
        this.settings = settings;
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JComboBox<String> mode = new JComboBox<>(new String[]{"CGA", "MDA"});
        mode.setSelectedItem(settings.getString("display").orElse("CGA"));
        JTextField text = gui.textField(settings.getString("screenTextFileName").orElse(""), 48);
        JButton browse = gui.button("Browse…");
        browse.addActionListener(event -> dialogs.chooseFile("Select screen text output file", "Save", null, true, List.of())
                .ifPresent(path -> text.setText(path.toString())));
        JPanel panel = gui.panel("insets dialog, fillx, wrap 2", "[][grow]", "");
        panel.add(label("Display adapter", mode));
        panel.add(mode);
        JPanel output = gui.section("Redirect output", "insets dialog, fillx, wrap 3", "[][grow,fill][]", "");
        output.add(label("Output file", text));
        output.add(text);
        output.add(browse);
        panel.add(output, "span, growx, gaptop 8, wrap");
        JButton cancel = gui.button("Cancel");
        cancel.addActionListener(event -> dispose());
        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> {
            settings.set("display", (String) mode.getSelectedItem());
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
