/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh.commands;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ShowTimer implements Command {
    private static final Logger LOGGER = LoggerFactory.getLogger(ShowTimer.class);
    public final static ShowTimer INS = new ShowTimer();

    @Override
    public void start(Control control) {
        if (StartTimer.INS.markTimeSP > 0) {
            long delta = System.currentTimeMillis() - StartTimer.INS.markTime[StartTimer.INS.markTimeSP - 1];
            LOGGER.info("SIMH: Timer running. Elapsed in milliseconds = {}", delta);
        } else {
            LOGGER.info("SIMH: No timer active");
        }
        control.clearCommand();
    }
}
