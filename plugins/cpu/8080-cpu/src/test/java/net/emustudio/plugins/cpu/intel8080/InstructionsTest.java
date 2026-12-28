/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

import net.emustudio.cpu.testsuite.Generator;
import net.emustudio.plugins.cpu.intel8080.suite.CpuRunnerImpl;
import net.emustudio.plugins.cpu.intel8080.suite.CpuVerifierImpl;
import org.junit.After;
import org.junit.Before;

public class InstructionsTest {
    public static final int REG_PAIR_BC = 0;
    public static final int REG_PAIR_HL = 2;
    public static final int REG_SP = 3;
    static final int REG_PAIR_DE = 1;
    static final int REG_PSW = 3;
    protected CpuRunnerImpl cpuRunnerImpl;
    protected CpuVerifierImpl cpuVerifierImpl;
    private CpuImpl cpu;

    @Before
    public void setUp() throws Exception {
        CpuFixture fixture = new CpuFixture();
        cpu = fixture.cpu;

        cpuRunnerImpl = new CpuRunnerImpl(cpu, fixture.memory);
        cpuVerifierImpl = new CpuVerifierImpl(cpu, fixture.memory);

        Generator.setRandomTestsCount(10);
    }

    @After
    public void tearDown() {
        cpu.destroy();
    }
}
