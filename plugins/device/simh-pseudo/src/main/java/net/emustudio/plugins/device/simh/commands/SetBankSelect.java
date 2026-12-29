/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh.commands;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SetBankSelect implements Command {
    private static final Logger LOGGER = LoggerFactory.getLogger(SetBankSelect.class);
    public final static SetBankSelect INS = new SetBankSelect();

    @Override
    public void write(byte data, Control control) {
        int bank = data & 0xFF;
        int banksCount = control.getMemory().getBanksCount();
        if (bank < banksCount) {
            control.getMemory().selectBank(bank);
        } else {
            LOGGER.warn("SIMH: Memory bank {} does not exist, the number of banks is {}", bank, banksCount);
        }
        control.clearCommand();
    }

    @Override
    public void start(Control control) {
        control.clearReadCommand();
    }
}
