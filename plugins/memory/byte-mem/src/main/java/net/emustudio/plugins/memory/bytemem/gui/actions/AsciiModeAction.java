/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui.actions;

import net.emustudio.plugins.memory.bytemem.gui.table.MemoryTableModel;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.util.Objects;

import static net.emustudio.emulib.application.ui.GUI.loadIcon;

public class AsciiModeAction extends AbstractAction {
    private final static String ICON_FILE = "/net/emustudio/plugins/memory/bytemem/gui/icons/ascii.png";
    private final MemoryTableModel tableModel;
    private final JToggleButton btnAsciiMode;

    public AsciiModeAction(MemoryTableModel tableModel, JToggleButton btnAsciiMode) {
        super("Toggle ASCII mode", loadIcon(ICON_FILE, AsciiModeAction.class));
        putValue(SHORT_DESCRIPTION, "Toggle ASCII mode");
        this.tableModel = Objects.requireNonNull(tableModel);
        this.btnAsciiMode = Objects.requireNonNull(btnAsciiMode);
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        tableModel.setAsciiMode(btnAsciiMode.isSelected());
    }
}
