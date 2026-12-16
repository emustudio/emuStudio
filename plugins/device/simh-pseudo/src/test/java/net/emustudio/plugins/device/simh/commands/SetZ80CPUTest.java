/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh.commands;

import org.junit.Test;

import static org.junit.Assert.assertTrue;

public class SetZ80CPUTest extends CommandTestBase {

    @Test
    public void testStartClearsCommand() {
        SetZ80CPU.INS.start(control);
        assertTrue(isCommandCleared());
    }
}

