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
