/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.actions.emulator;

import net.emustudio.application.emulation.EmulationController;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.util.Optional;

public class StepAction extends AbstractAction {

    private final EmulationController emulationController;

    public StepAction(EmulationController emulationController) {
        super("Step", new ImageIcon(StepAction.class.getResource("/net/emustudio/application/gui/dialogs/go-next.png")));
        putValue(SHORT_DESCRIPTION, "Step forward");
        this.emulationController = emulationController;
    }

    @Override
    public void actionPerformed(ActionEvent actionEvent) {
        Optional.ofNullable(emulationController).ifPresent(EmulationController::step);
    }
}
