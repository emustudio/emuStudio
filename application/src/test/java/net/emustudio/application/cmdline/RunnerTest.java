/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import org.junit.Test;
import picocli.CommandLine;

import static org.junit.Assert.assertTrue;

public class RunnerTest {

    @Test
    public void testNoGuiGivenBeforeAndAfterAutomationStaysOn() {
        Runner runner = new Runner();
        new CommandLine(runner).parseArgs("--no-gui", "automation", "--no-gui");
        assertTrue(runner.noGui);
    }
}
