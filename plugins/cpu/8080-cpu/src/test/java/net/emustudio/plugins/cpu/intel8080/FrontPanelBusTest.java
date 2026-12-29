/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

import net.emustudio.emulib.plugin.cpu.CPU.RunState;
import net.emustudio.plugins.cpu.intel8080.api.FrontPanelBus;
import net.emustudio.plugins.cpu.intel8080.api.FrontPanelBus.Sample;
import net.emustudio.plugins.cpu.intel8080.api.FrontPanelBus.Signal;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import static net.emustudio.plugins.cpu.intel8080.api.FrontPanelBus.Signal.*;
import static org.junit.Assert.*;

public class FrontPanelBusTest {
    private final CpuFixture fixture = new CpuFixture();
    private final CpuImpl cpu = fixture.cpu;
    private final EmulatorEngine engine = cpu.getEngine();
    private final FrontPanelBus bus = fixture.frontPanel;

    public FrontPanelBusTest() throws Exception {
    }

    @Before
    public void setUp() {
        fixture.setProgram(0);
        cpu.reset(0);
        bus.setCaptured(true);
    }

    @After
    public void tearDown() {
        cpu.pause();
        cpu.destroy();
    }

    @Test
    public void testExamineAndDepositMoveTheProgramCounterAndWrapAround() {
        fixture.setProgram(0xFFFF, 0x3E);
        bus.examine(0xFFFF);
        assertEquals(0xFFFF, cpu.getInstructionLocation());
        assertBus(0xFFFF, 0x3E, MEMR);

        bus.depositNext((byte) 0x76);
        assertEquals(0, cpu.getInstructionLocation());
        assertEquals(0x76, fixture.memory.read(0).intValue());
        assertBus(0, 0x76, WO);

        cpu.step();
        assertBus(0, 0x76, MEMR, M1, HLTA);

        bus.examineNext();
        bus.deposit((byte) 0xAA);
        assertEquals(2, cpu.getInstructionLocation());
        assertEquals((byte) 0xAA, fixture.memory.read(2).byteValue());
    }

    @Test
    public void testInstructionsLeaveTheirLastTransferOnTheBus() {
        // EI; IN FFh; OUT 10h; PUSH PSW; POP B
        fixture.setProgram(0, 0xFB, 0xDB, 0xFF, 0xD3, 0x10, 0xF5, 0xC1);
        engine.SP = 0x200;
        cpu.step();
        assertBus(0, 0xFB, MEMR, M1, INTE);
        cpu.step();
        assertBus(0xFFFF, engine.regs[EmulatorEngine.REG_A], INP, INTE);
        int a = engine.regs[EmulatorEngine.REG_A];
        cpu.step();
        assertBus(0x1010, a, OUT, WO, INTE);
        cpu.step();
        assertBus(0x1FF, a, STACK, WO, INTE);
        cpu.step();
        assertBus(0x1FF, a, STACK, MEMR, INTE);
    }

    @Test
    public void testBranchesLeaveTheirLastTransferOnTheBus() {
        // JZ 1234h (not taken); RZ (not taken); CALL 0110h ... RET
        fixture.setProgram(0, 0xCA, 0x34, 0x12, 0xC8, 0xCD, 0x10, 0x01);
        fixture.setProgram(0x110, 0xC9);
        engine.SP = 0x200;
        engine.flags &= ~EmulatorEngine.FLAG_Z;
        cpu.step();
        assertBus(2, 0x12, MEMR);
        cpu.step();
        assertBus(3, 0xC8, MEMR, M1);
        cpu.step();
        assertBus(0x1FF, 0x00, STACK, WO);
        cpu.step();
        assertBus(0x1FF, 0x00, STACK, MEMR);
    }

    @Test
    public void testAcceptedInterruptIsOnTheBus() {
        fixture.setProgram(0, 0xFB, 0x00); // EI; NOP
        engine.SP = 0x200;
        cpu.step();
        cpu.step();
        fixture.context.signalInterrupt(new byte[]{(byte) 0xD7}); // RST 2
        cpu.step();

        assertEquals(0x10, cpu.getInstructionLocation());
        assertBus(2, 0xD7, INT, M1);
        assertBus(2, 0xD7, INT, M1);
    }

    @Test
    public void testAcceptedInterruptIsSeenOnceAfterNextInstructions() {
        fixture.setProgram(0, 0xFB, 0x00); // EI; NOP
        engine.SP = 0x200;
        cpu.step();
        cpu.step();
        fixture.context.signalInterrupt(new byte[]{(byte) 0xD7}); // RST 2
        cpu.step();
        cpu.step();

        assertBus(0x10, 0, MEMR, M1, INT);
        assertBus(0x10, 0, MEMR, M1);
    }

    @Test
    public void testProtectedMemoryIgnoresWritesOfThePanelAndTheProgram() {
        fixture.setProgram(0, 0x32, 0x34, 0x12); // STA 1234h
        engine.regs[EmulatorEngine.REG_A] = 0x5A;
        bus.setWriteProtected(true);
        assertThrows(IllegalStateException.class, () -> bus.deposit((byte) 1));

        cpu.step();
        assertEquals(0, fixture.memory.read(0x1234).intValue());
        assertBus(0x1234, 0x5A, PROT, WO);

        bus.setWriteProtected(false);
        bus.examine(0);
        cpu.step();
        assertEquals(0x5A, fixture.memory.read(0x1234).intValue());
        assertBus(0x1234, 0x5A, WO);
    }

    @Test
    public void testBusIsNotFollowedUntilThePanelAsks() {
        bus.setCaptured(false);
        fixture.setProgram(0, 0x3E, 0x42); // MVI A, 42h
        cpu.step();
        assertBus(0, 0);

        bus.setCaptured(true);
        bus.examine(0);
        cpu.step();
        assertBus(1, 0x42, MEMR);
    }

    @Test(timeout = 10000)
    public void testPanelCannotTouchMemoryWhileTheCpuRuns() throws Exception {
        fixture.setProgram(0, 0xC3, 0, 0); // JMP 0
        Thread thread = new Thread(cpu::run);
        thread.start();
        try {
            while (fixture.context.getRunState() != RunState.STATE_RUNNING) {
                Thread.onSpinWait();
            }
            assertThrows(IllegalStateException.class, () -> bus.examine(0));
            assertThrows(IllegalStateException.class, () -> bus.deposit((byte) 1));
        } finally {
            cpu.pause();
            thread.join();
        }
        assertEquals((byte) 0xC3, fixture.memory.read(0).byteValue());
    }

    @Test(timeout = 10000)
    public void testPanelCanStartFollowingTheBusWhileTheCpuRuns() throws Exception {
        bus.setCaptured(false);
        fixture.setProgram(0, 0xC3, 0, 0); // JMP 0
        Thread thread = new Thread(cpu::run);
        thread.start();
        try {
            while (fixture.context.getRunState() != RunState.STATE_RUNNING) {
                Thread.onSpinWait();
            }
            assertFalse(bus.sample().isActive(MEMR));
            bus.setCaptured(true);
            while (!bus.sample().isActive(MEMR)) {
                Thread.onSpinWait();
            }
        } finally {
            cpu.pause();
            thread.join();
        }
    }

    private void assertBus(int address, int data, Signal... signals) {
        Sample sample = bus.sample();
        assertEquals(address, sample.getAddress());
        assertEquals(data, sample.getData());
        Set<Signal> active = EnumSet.allOf(Signal.class).stream().filter(sample::isActive).collect(Collectors.toSet());
        assertEquals(Set.copyOf(Arrays.asList(signals)), active);
    }
}
