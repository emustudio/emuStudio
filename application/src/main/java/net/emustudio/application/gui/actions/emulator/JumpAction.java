/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.actions.emulator;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.ui.ExtendedDialogs;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.util.Objects;
import java.util.concurrent.CompletionException;

public class JumpAction extends AbstractAction {
    private final EmulationController controller;
    private final ExtendedDialogs dialogs;
    private final Runnable refreshDebugTable;

    public JumpAction(EmulationController controller, ExtendedDialogs dialogs, Runnable refreshDebugTable) {
        super("Jump...", new ImageIcon(JumpAction.class.getResource("/net/emustudio/application/gui/dialogs/go-jump.png")));
        putValue(SHORT_DESCRIPTION, "Jump to address");
        this.controller = Objects.requireNonNull(controller);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.refreshDebugTable = Objects.requireNonNull(refreshDebugTable);
    }

    @Override
    public void actionPerformed(ActionEvent actionEvent) {
        dialogs.readInteger("Memory address:", "Jump to address", 0).ifPresent(
                address -> controller.setInstructionLocation(address).whenComplete(
                        (result, error) -> SwingUtilities.invokeLater(() -> {
                            if (error == null) {
                                refreshDebugTable.run();
                            } else {
                                Throwable cause = (error instanceof CompletionException) ? error.getCause() : error;
                                dialogs.showError("Cannot jump: " + cause.getMessage(), "Jump to address");
                            }
                        })
                )
        );
    }
}
