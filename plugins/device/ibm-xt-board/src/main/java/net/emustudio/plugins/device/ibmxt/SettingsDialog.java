/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class SettingsDialog extends DialogBase {
    private final GUI gui;
    private final Dialogs dialogs;
    private final PluginSettings settings;

    SettingsDialog(JFrame parent, GUI gui, Dialogs dialogs, PluginSettings settings) {
        super(parent, "IBM PC/XT motherboard settings", true);
        this.gui = gui;
        this.dialogs = dialogs;
        this.settings = settings;
        buildContent();
    }

    @Override protected JComponent initializeComponents() {
        JTextField bios = gui.textField(settings.getString("firmwareFileName").orElse("xt-bios.bin"), 28);
        JTextField keys = gui.textField(settings.getString("keyboardFileName").orElse(""), 28);
        JSpinner delay = new JSpinner(new SpinnerNumberModel(settings.getInt("keyboardDelayMillis").orElse(2500).intValue(),
                0, Integer.MAX_VALUE, 100));
        JPanel panel = gui.panel("insets dialog, fill", "[][grow]", "");
        panel.add(gui.label("System BIOS ROM:"));
        panel.add(bios, "growx, wrap");
        panel.add(gui.label("Keyboard scan-code file:"));
        panel.add(keys, "growx, wrap");
        panel.add(gui.label("Keyboard delay (ms):"));
        panel.add(delay, "wrap");
        panel.add(gui.label("Reset the computer to apply changes."), "span, wrap");
        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> {
            try {
                DeviceImpl.firmware(Path.of(bios.getText().trim()));
                String keyPath = keys.getText().trim();
                if (!keyPath.isEmpty() && !Files.isRegularFile(Path.of(keyPath))) throw new IOException("Keyboard file is missing");
                settings.set("firmwareFileName", bios.getText().trim());
                settings.set("keyboardFileName", keyPath);
                settings.set("keyboardDelayMillis", (Integer) delay.getValue());
                dispose();
            } catch (IOException | RuntimeException error) {
                dialogs.showError(error.getMessage(), getTitle());
            }
        });
        getRootPane().setDefaultButton(save);
        panel.add(save, "span, align right");
        return panel;
    }
}
