/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.gui.actions;

import net.emustudio.application.gui.ExtendedDialogs;
import net.emustudio.application.gui.settings.SettingsDialog;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.PluginDescriptor;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Opens settings of all plugins of the computer which declare some.
 */
public class SettingsAction extends AbstractAction {
    private final JFrame parent;
    private final VirtualComputer computer;
    private final ExtendedDialogs dialogs;

    public SettingsAction(JFrame parent, VirtualComputer computer, ExtendedDialogs dialogs) {
        super("Settings...");
        this.parent = Objects.requireNonNull(parent);
        this.computer = Objects.requireNonNull(computer);
        this.dialogs = Objects.requireNonNull(dialogs);

        putValue(MNEMONIC_KEY, KeyEvent.VK_S);
    }

    @Override
    public void actionPerformed(ActionEvent actionEvent) {
        List<SettingsDialog.Plugin> plugins = new ArrayList<>();
        for (VirtualComputer.ComputerPlugin plugin : computer.getPlugins()) {
            PluginDescriptor descriptor = plugin.getDescriptor();
            if (!descriptor.getSettings().isEmpty()) {
                plugins.add(new SettingsDialog.Plugin(
                        typeName(descriptor.getType()) + ": " + plugin.getConfig().getPluginName(),
                        descriptor,
                        new PluginSettingsImpl(
                                descriptor, plugin.getConfig().getPluginSettings(), computer.getComputerConfig(), () -> {
                        })
                ));
            }
        }
        if (plugins.isEmpty()) {
            dialogs.showInfo("No plugin of this computer has settings.", "Settings");
            return;
        }
        new SettingsDialog(parent, plugins, computer.getComputerConfig()::save, dialogs).setVisible(true);
    }

    private static String typeName(PluginDescriptor.Type type) {
        switch (type) {
            case COMPILER:
                return "Compiler";
            case CPU:
                return "CPU";
            case MEMORY:
                return "Memory";
            default:
                return "Device";
        }
    }
}
