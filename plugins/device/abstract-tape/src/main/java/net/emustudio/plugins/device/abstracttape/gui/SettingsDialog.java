/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.abstracttape.gui;

import net.emustudio.emulib.application.settings.CannotUpdateSettingException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.util.Objects;

public class SettingsDialog extends DialogBase {
    private final static Logger LOGGER = LoggerFactory.getLogger(SettingsDialog.class);

    private final PluginSettings settings;
    private final Dialogs dialogs;
    private final GUI gui;
    private final TapeGui tapeGui;
    private final JCheckBox chkAlwaysOnTop = new JCheckBox("Always on top");
    private final JCheckBox chkShowAtStartup = new JCheckBox("Show GUI at startup");

    public SettingsDialog(JFrame parent, PluginSettings settings, Dialogs dialogs, TapeGui tapeGui, String title, GUI gui) {
        super(parent, title + " Settings", false);
        this.gui = Objects.requireNonNull(gui);
        this.settings = Objects.requireNonNull(settings);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.tapeGui = tapeGui;

        setResizable(false);

        chkAlwaysOnTop.setSelected(settings.getBoolean("alwaysOnTop").orElse(false));
        chkShowAtStartup.setSelected(settings.getBoolean("showAtStartup").orElse(false));

        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        chkAlwaysOnTop.addActionListener(e -> {
            if (tapeGui != null) {
                tapeGui.setAlwaysOnTop(chkAlwaysOnTop.isSelected());
            }
        });

        JButton btnSave = gui.button("Save");
        gui.buttonMakePrimary(btnSave);
        btnSave.addActionListener(e -> {
            try {
                settings.set("alwaysOnTop", chkAlwaysOnTop.isSelected());
                settings.set("showAtStartup", chkShowAtStartup.isSelected());
            } catch (CannotUpdateSettingException ex) {
                LOGGER.error("Could not save abstract tape settings", ex);
                dialogs.showError("Could not save abstract tape settings. Please see log file for more details.", "Save settings");
            }
            dispose();
        });

        JPanel content = gui.panel("insets dialog", "[grow]", "[][][grow][]");
        content.add(chkAlwaysOnTop, "wrap");
        content.add(chkShowAtStartup, "wrap");
        content.add(new JPanel(), "grow, wrap");
        content.add(btnSave, "align right");

        return content;
    }
}
