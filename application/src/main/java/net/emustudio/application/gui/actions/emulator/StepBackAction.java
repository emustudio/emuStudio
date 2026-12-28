/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.actions.emulator;

import net.emustudio.application.gui.debugtable.DebugTableModel;
import net.emustudio.application.emulation.EmulationController;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.util.Objects;

public class StepBackAction extends AbstractAction {

    private final EmulationController controller;
    private final DebugTableModel debugTableModel;
    private final Runnable refreshDebugTable;

    public StepBackAction(EmulationController controller, DebugTableModel debugTableModel, Runnable refreshDebugTable) {
        super("Step Back", new ImageIcon(StepBackAction.class.getResource("/net/emustudio/application/gui/dialogs/go-previous.png")));
        putValue(SHORT_DESCRIPTION, "Step back");
        this.controller = Objects.requireNonNull(controller);
        this.debugTableModel = Objects.requireNonNull(debugTableModel);
        this.refreshDebugTable = Objects.requireNonNull(refreshDebugTable);
    }

    @Override
    public void actionPerformed(ActionEvent actionEvent) {
        controller.setInstructionLocation(debugTableModel.guessPreviousInstructionLocation())
                .thenRun(() -> SwingUtilities.invokeLater(refreshDebugTable));
    }
}
