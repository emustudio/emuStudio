/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.plus3;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.io.IOException;
import java.nio.file.Path;

final class SettingsDialog extends DialogBase {
    private final GUI gui;
    private final Dialogs dialogs;
    private final PluginSettings settings;
    private final JTextField startupImage;

    SettingsDialog(JFrame parent, String title, GUI gui, Dialogs dialogs, PluginSettings settings) {
        super(parent, title + " Settings", false);
        this.gui = gui;
        this.dialogs = dialogs;
        this.settings = settings;
        startupImage = gui.textField(settings.getString(DeviceImpl.IMAGE_FILE_NAME).orElse(""), 35);
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JLabel label = gui.label("Startup disk image");
        label.setLabelFor(startupImage);
        JButton browse = gui.button("Browse…");
        browse.addActionListener(event -> DeviceImpl.chooseImage(dialogs, "Open", startupImage.getText())
                .ifPresent(path -> startupImage.setText(path.toString())));
        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> save());
        JButton cancel = gui.button("Cancel");
        cancel.addActionListener(event -> dispose());
        getRootPane().setDefaultButton(save);

        JPanel panel = gui.panel("insets dialog, fillx, wrap 3", "[][grow][]", "");
        panel.add(label);
        panel.add(startupImage, "growx");
        panel.add(browse);
        panel.add(save, "span, split 2, align right, gaptop 8");
        panel.add(cancel);
        return panel;
    }

    private void save() {
        String path = startupImage.getText().strip();
        try {
            if (!path.isEmpty()) {
                DskImage.open(Path.of(path));
            }
            settings.set(DeviceImpl.IMAGE_FILE_NAME, path);
        } catch (IOException | RuntimeException error) {
            dialogs.showError(error.getMessage(), "Cannot save startup disk image");
            return;
        }
        dispose();
    }
}
