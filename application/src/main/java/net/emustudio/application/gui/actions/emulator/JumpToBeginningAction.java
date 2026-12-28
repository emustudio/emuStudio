/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.actions.emulator;

import net.emustudio.application.emulation.EmulationController;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.util.Objects;

public class JumpToBeginningAction extends AbstractAction {
    private final EmulationController controller;
    private final Runnable refreshDebugTable;

    public JumpToBeginningAction(EmulationController controller, Runnable refreshDebugTable) {
        super(
                "Jump to beginning",
                new ImageIcon(JumpToBeginningAction.class.getResource("/net/emustudio/application/gui/dialogs/go-first.png"))
        );
        putValue(SHORT_DESCRIPTION, "Jump to beginning");
        this.controller = Objects.requireNonNull(controller);
        this.refreshDebugTable = Objects.requireNonNull(refreshDebugTable);
    }

    @Override
    public void actionPerformed(ActionEvent actionEvent) {
        controller.setInstructionLocation(0).thenRun(() -> SwingUtilities.invokeLater(refreshDebugTable));
    }
}
