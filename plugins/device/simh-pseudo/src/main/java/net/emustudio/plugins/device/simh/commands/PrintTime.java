/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh.commands;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PrintTime implements Command {
    private static final Logger LOGGER = LoggerFactory.getLogger(PrintTime.class);
    public final static PrintTime INS = new PrintTime();

    @Override
    public void start(Control control) {
        LOGGER.info("SIMH: Current time in milliseconds = {}", System.currentTimeMillis());
        control.clearCommand();
    }
}
