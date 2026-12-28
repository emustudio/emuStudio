/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh.commands;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class StopTimer implements Command {
    private static final Logger LOGGER = LoggerFactory.getLogger(StopTimer.class);
    public final static StopTimer INS = new StopTimer();

    @Override
    public void start(Control control) {
        if (StartTimer.INS.markTimeSP > 0) {
            StartTimer.INS.markTimeSP -= 1;
            long delta = System.currentTimeMillis() - StartTimer.INS.markTime[StartTimer.INS.markTimeSP];
            LOGGER.info("SIMH: Timer stopped. Elapsed time in milliseconds = {}", delta);
        } else {
            LOGGER.info("SIMH: No timer active");
        }
        control.clearCommand();
    }
}
