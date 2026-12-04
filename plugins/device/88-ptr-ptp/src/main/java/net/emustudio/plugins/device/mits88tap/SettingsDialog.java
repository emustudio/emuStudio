/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88tap;

import net.emustudio.emulib.application.settings.CannotUpdateSettingException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;

final class SettingsDialog extends DialogBase {
    static final String SHOW_GUI_AT_STARTUP = "showGuiAtStartup";
    private final PluginSettings settings;
    private final Dialogs dialogs;
    private final GUI gui;
    private final JCheckBox showGuiAtStartup = new JCheckBox("Show GUI at startup");
    private final JTextField statusPort = new JTextField(6);
    private final JTextField dataPort = new JTextField(6);
    private final TapePorts savedPorts;

    SettingsDialog(JFrame parent, PluginSettings settings, Dialogs dialogs, GUI gui) {
        super(parent, "Altair PTR/PTP Settings", true);
        this.settings = settings;
        this.dialogs = dialogs;
        this.gui = gui;
        showGuiAtStartup.setSelected(settings.getBoolean(SHOW_GUI_AT_STARTUP).orElse(false));
        savedPorts = TapePorts.load(settings);
        statusPort.setText(String.format("0x%02X", savedPorts.status));
        dataPort.setText(String.format("0x%02X", savedPorts.data));
        setResizable(false);
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel content = gui.panel("insets dialog", "[][grow,fill]", "[][][][][]");
        content.add(showGuiAtStartup, "span, wrap");
        JLabel statusLabel = gui.label("Status port");
        statusLabel.setLabelFor(statusPort);
        content.add(statusLabel);
        content.add(statusPort, "wrap");
        JLabel dataLabel = gui.label("Data port");
        dataLabel.setLabelFor(dataPort);
        content.add(dataLabel);
        content.add(dataPort, "wrap");
        content.add(gui.label("Reopen the computer to apply port changes."), "span, wrap");
        JButton save = gui.button("Save");
        gui.buttonMakePrimary(save);
        getRootPane().setDefaultButton(save);
        save.addActionListener(event -> {
            try {
                TapePorts ports = TapePorts.parse(statusPort.getText(), dataPort.getText());
                settings.set(SHOW_GUI_AT_STARTUP, showGuiAtStartup.isSelected());
                if (ports.status != savedPorts.status || ports.data != savedPorts.data) {
                    settings.set(TapePorts.SETTING, ports.settingValue());
                }
                dispose();
            } catch (CannotUpdateSettingException | IllegalArgumentException e) {
                dialogs.showError(e.getMessage(), "Save settings");
            }
        });
        content.add(save, "span, align right, gaptop 12");
        return content;
    }
}
