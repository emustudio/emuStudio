/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh.commands;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SetZ80CPU implements Command {
    private static final Logger LOGGER = LoggerFactory.getLogger(SetZ80CPU.class);
    public final static SetZ80CPU INS = new SetZ80CPU();

    @Override
    public void start(Control control) {
        LOGGER.warn("SIMH: Set Z80 CPU command is not supported");
        control.clearCommand();
    }
}
