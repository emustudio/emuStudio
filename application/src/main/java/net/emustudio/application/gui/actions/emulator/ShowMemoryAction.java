/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.actions.emulator;

import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.application.ui.ExtendedDialogs;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.util.Objects;

public class ShowMemoryAction extends AbstractAction {

    private final VirtualComputer computer;
    private final ExtendedDialogs dialogs;

    public ShowMemoryAction(VirtualComputer computer, ExtendedDialogs dialogs) {
        super("Show memory...", new ImageIcon(ShowMemoryAction.class.getResource("/net/emustudio/application/gui/dialogs/grid_memory.gif")));
        putValue(SHORT_DESCRIPTION, "Show operating memory");
        this.computer = Objects.requireNonNull(computer);
        this.dialogs = Objects.requireNonNull(dialogs);
    }

    @Override
    public void actionPerformed(ActionEvent actionEvent) {
        computer.getMemory()
                .filter(Memory::isGuiSupported)
                .ifPresentOrElse(
                        Memory::showGUI,
                        () -> dialogs.showInfo("Memory GUI is not supported", "Show Memory")
                );
    }
}
