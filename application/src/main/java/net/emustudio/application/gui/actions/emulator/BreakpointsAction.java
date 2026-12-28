/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.actions.emulator;

import net.emustudio.application.gui.dialogs.BreakpointDialog;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.util.Objects;
import java.util.function.Supplier;

public class BreakpointsAction extends AbstractAction {
    private final Supplier<BreakpointDialog> createDialog;
    private BreakpointDialog dialog;

    public BreakpointsAction(Supplier<BreakpointDialog> createDialog) {
        super(
                "Breakpoints...",
                new ImageIcon(BreakpointsAction.class.getResource("/net/emustudio/application/gui/dialogs/breakpoints.png"))
        );
        putValue(SHORT_DESCRIPTION, "Show all breakpoints");
        this.createDialog = Objects.requireNonNull(createDialog);
    }

    @Override
    public void actionPerformed(ActionEvent actionEvent) {
        if (dialog == null || !dialog.isDisplayable()) {
            dialog = createDialog.get();
        }
        dialog.setVisible(true);
        dialog.toFront();
    }
}
