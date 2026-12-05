/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcxebec;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.pcdrive.gui.ControllerChannels;

import javax.swing.*;
import java.util.List;

/** Xebec routing and option ROM configuration. */
final class ControllerSettingsDialog extends DialogBase {
    private final GUI gui;
    private final Dialogs dialogs;
    private final PluginSettings settings;
    private final ControllerChannels channels;
    private final JTextField rom;

    ControllerSettingsDialog(JFrame parent, GUI gui, Dialogs dialogs, PluginSettings settings,
                             int defaultIrq, int defaultDma) {
        super(parent, "IBM Xebec adapter settings", true);
        this.gui = gui;
        this.dialogs = dialogs;
        this.settings = settings;
        channels = new ControllerChannels(settings, defaultIrq, defaultDma);
        rom = gui.textField(settings.getString("firmwareFileName").orElse(""), 28);
        buildContent();
    }

    @Override protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog, fillx, wrap 3", "[][grow][]", "");
        channels.addRows(gui, panel);
        JLabel romLabel = gui.label("Option ROM");
        romLabel.setLabelFor(rom);
        panel.add(romLabel);
        panel.add(rom, "growx");
        JButton browse = gui.button("Browse…");
        browse.addActionListener(event -> dialogs.chooseFile("Select an option ROM", "Select", null, false,
                List.of(new FileType("ROM images", "bin", "rom"))).ifPresent(path -> rom.setText(path.toString())));
        panel.add(browse);
        panel.add(gui.label("Reopen the computer to apply changes."), "span, gaptop 8, wrap");
        JButton cancel = gui.button("Cancel");
        cancel.addActionListener(event -> dispose());
        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> {
            if (!channels.commitEdits(dialogs, getTitle())) return;
            channels.save();
            settings.set("firmwareFileName", rom.getText().trim());
            dispose();
        });
        getRootPane().setDefaultButton(save);
        panel.add(cancel, "span, split 2, align right, gaptop 8");
        panel.add(save);
        return panel;
    }
}
