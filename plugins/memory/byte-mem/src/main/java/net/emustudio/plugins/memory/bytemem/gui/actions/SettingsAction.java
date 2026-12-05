/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui.actions;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;

import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import net.emustudio.plugins.memory.bytemem.MemoryImpl;
import net.emustudio.plugins.memory.bytemem.gui.SettingsDialog;
import net.emustudio.plugins.memory.bytemem.gui.table.MemoryTable;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.util.Objects;

import static net.emustudio.emulib.application.ui.GUI.loadIcon;

public class SettingsAction extends AbstractAction {
    private final static String ICON_FILE = "/net/emustudio/plugins/memory/bytemem/gui/icons/compiler.png";
    private final Dialogs dialogs;
    private final JDialog parent;
    private final MemoryContextImpl context;
    private final MemoryImpl memory;
    private final MemoryTable table;
    private final PluginSettings settings;
    private final GUI gui;
    private SettingsDialog settingsDialog;

    public SettingsAction(Dialogs dialogs, JDialog parent, MemoryImpl memory, MemoryContextImpl context,
                          MemoryTable table, PluginSettings settings, GUI gui) {
        super("Erase memory", loadIcon(ICON_FILE, SettingsAction.class));
        this.memory = Objects.requireNonNull(memory);
        this.context = Objects.requireNonNull(context);
        this.table = Objects.requireNonNull(table);
        this.settings = Objects.requireNonNull(settings);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.parent = Objects.requireNonNull(parent);
        this.gui = gui;
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        if (settingsDialog != null && settingsDialog.isDisplayable()) {
            settingsDialog.toFront();
            return;
        }
        settingsDialog = new SettingsDialog(parent, memory, context, table, settings, dialogs, gui);
        settingsDialog.setVisible(true);
    }
}
