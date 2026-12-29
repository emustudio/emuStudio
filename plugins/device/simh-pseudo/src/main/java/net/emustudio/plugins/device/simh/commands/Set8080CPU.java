/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh.commands;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Set8080CPU implements Command {
    private static final Logger LOGGER = LoggerFactory.getLogger(Set8080CPU.class);
    public final static Set8080CPU INS = new Set8080CPU();

    @Override
    public void start(Control control) {
        LOGGER.warn("SIMH: Set 8080 CPU command is not supported");
        control.clearCommand();
    }
}
