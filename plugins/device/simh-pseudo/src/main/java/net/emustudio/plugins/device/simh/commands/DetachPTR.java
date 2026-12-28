/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh.commands;

import net.emustudio.plugins.device.mits88tap.api.PaperTapeContext;

public class DetachPTR implements Command {
    public final static DetachPTR INS = new DetachPTR();

    @Override
    public void start(Control control) {
        control.getPaperTape().ifPresent(PaperTapeContext::detachReader);
        control.clearCommand();
    }
}
