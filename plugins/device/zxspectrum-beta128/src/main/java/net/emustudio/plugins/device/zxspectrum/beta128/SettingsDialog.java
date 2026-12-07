/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.zxspectrum.beta128.disk.TrdImage;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static net.emustudio.plugins.device.zxspectrum.beta128.DeviceImpl.DEFAULT_ROM;
import static net.emustudio.plugins.device.zxspectrum.beta128.DeviceImpl.IMAGE_SETTING;
import static net.emustudio.plugins.device.zxspectrum.beta128.DeviceImpl.ROM_SETTING;

final class SettingsDialog extends DialogBase {
    private final GUI gui;
    private final Dialogs dialogs;
    private final PluginSettings settings;
    private final BetaController controller;

    SettingsDialog(JFrame parent, GUI gui, Dialogs dialogs, PluginSettings settings, BetaController controller) {
        super(parent, "Beta 128 Disk settings", false);
        this.gui = gui;
        this.dialogs = dialogs;
        this.settings = settings;
        this.controller = controller;
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog, fillx, wrap 3", "[][grow,fill][]", "");
        JTextField rom = gui.textField(settings.getString(ROM_SETTING).orElse(DEFAULT_ROM), 38);
        JTextField image = gui.textField(settings.getString(IMAGE_SETTING).orElse(""), 38);
        addFileField(panel, "TR-DOS ROM", rom, new FileType("ROM images", "rom", "bin"));
        addFileField(panel, "Startup disk image", image, DriveDialog.TRD_IMAGE);

        JButton cancel = gui.button("Cancel");
        cancel.addActionListener(event -> dispose());
        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> save(rom.getText().trim(), image.getText().trim()));
        getRootPane().setDefaultButton(save);
        panel.add(cancel, "span, split 2, align right, gaptop 8");
        panel.add(save);
        return panel;
    }

    private void addFileField(JPanel panel, String labelText, JTextField input, FileType type) {
        JLabel label = gui.label(labelText);
        label.setLabelFor(input);
        JButton browse = gui.button("Browse…");
        browse.getAccessibleContext().setAccessibleName("Browse for " + labelText);
        browse.addActionListener(event -> dialogs.chooseFile(labelText, "Select", null, false, List.of(type))
                .ifPresent(path -> input.setText(path.toString())));
        panel.add(label);
        panel.add(input);
        panel.add(browse);
    }

    private void save(String rom, String image) {
        try {
            new TrDosRom(Path.of(rom));
            if (!image.isEmpty()) {
                Path path = Path.of(image);
                if (controller.mountedPath().filter(path.toAbsolutePath().normalize()::equals).isEmpty()) {
                    try (TrdImage ignored = TrdImage.open(path, false)) {
                        // Reject invalid images before saving.
                    }
                }
            }
            settings.set(ROM_SETTING, rom);
            settings.set(IMAGE_SETTING, image);
        } catch (IOException | RuntimeException error) {
            dialogs.showError(error.getMessage(), getTitle());
            return;
        }
        dispose();
    }
}
