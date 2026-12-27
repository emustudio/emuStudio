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
package net.emustudio.application.gui.actions.emulator;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.ExtendedDialogs;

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
