/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80;

import net.emustudio.cpu.testsuite.Generator;
import net.emustudio.cpu.testsuite.memory.ByteMemoryStub;
import net.emustudio.plugins.cpu.zilogZ80.suite.CpuRunnerImpl;
import net.emustudio.plugins.cpu.zilogZ80.suite.CpuVerifierImpl;
import org.junit.After;
import org.junit.Before;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertTrue;

public class InstructionsTest {
    static final int REG_PAIR_BC = 0;
    static final int REG_PAIR_DE = 1;
    static final int REG_PAIR_HL = 2;
    static final int REG_SP = 3;
    private final List<FakeByteDevice> devices = new ArrayList<>();
    CpuRunnerImpl cpuRunnerImpl;
    CpuVerifierImpl cpuVerifierImpl;
    protected CpuImpl cpu;
    protected ByteMemoryStub memory;

    @Before
    public void setUp() throws Exception {
        CpuFixture fixture = new CpuFixture();
        cpu = fixture.cpu;
        memory = fixture.memory;

        for (int i = 0; i < 256; i++) {
            FakeByteDevice device = new FakeByteDevice();
            devices.add(device);
            assertTrue(fixture.context.attachDevice(i, device));
        }

        cpuRunnerImpl = new CpuRunnerImpl(cpu, memory, devices);
        cpuVerifierImpl = new CpuVerifierImpl(cpu, memory, devices);

        Generator.setRandomTestsCount(10);
    }

    @After
    public void tearDown() {
        cpu.destroy();
    }
}
