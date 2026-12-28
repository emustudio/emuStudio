/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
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
