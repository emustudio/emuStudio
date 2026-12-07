/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcparallel;

import net.emustudio.emulib.application.settings.CannotUpdateSettingException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import java.util.EnumMap;
import java.util.List;

final class SettingsDialog extends DialogBase {
    private final GUI gui;
    private final Dialogs dialogs;
    private final PluginSettings settings;

    SettingsDialog(JFrame parent, GUI gui, Dialogs dialogs, PluginSettings settings) {
        super(parent, "PC Parallel Printer settings", false);
        this.gui = gui;
        this.dialogs = dialogs;
        this.settings = settings;
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog, fillx, wrap 3", "[][grow,fill][]", "");
        var switches = new EnumMap<DeviceImpl.Port, JCheckBox>(DeviceImpl.Port.class);
        var paths = new EnumMap<DeviceImpl.Port, JTextField>(DeviceImpl.Port.class);
        panel.add(gui.label("Enabled port"));
        panel.add(gui.label("Capture file"), "span 2, wrap");
        for (DeviceImpl.Port port : DeviceImpl.Port.values()) {
            var enabled = new JCheckBox(port.toString(), settings.getBoolean(port.enabledKey()).orElse(true));
            var path = gui.textField(settings.getString(port.captureKey()).orElse(""), 32);
            var browse = gui.button("Browse…");
            browse.addActionListener(event -> dialogs.chooseFile("Select capture file for " + port,
                    "Select", null, false, List.of()).ifPresent(file -> path.setText(file.toString())));
            switches.put(port, enabled);
            paths.put(port, path);
            path.getAccessibleContext().setAccessibleName("Capture file for " + port);
            panel.add(enabled);
            panel.add(path);
            panel.add(browse);
        }
        panel.add(gui.label("Captured bytes are appended to the file. Settings take effect when reopened."), "span, wrap");
        var cancel = gui.button("Cancel");
        cancel.addActionListener(event -> dispose());
        var save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> {
            try {
                for (DeviceImpl.Port port : DeviceImpl.Port.values()) {
                    settings.set(port.enabledKey(), switches.get(port).isSelected());
                    settings.set(port.captureKey(), paths.get(port).getText().trim());
                }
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
}
