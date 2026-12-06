/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

import net.emustudio.cpu.testsuite.memory.ByteMemoryStub;
import net.emustudio.emulib.Numbers;
import net.emustudio.plugins.cpu.intel8080.api.Context8080.Sample;
import net.emustudio.plugins.cpu.intel8080.api.Context8080.Signal;
import org.junit.Before;
import org.junit.Test;

import static net.emustudio.plugins.cpu.intel8080.api.Context8080.Signal.*;
import static org.junit.Assert.*;

public class FrontPanelBusTest {
    private final ByteMemoryStub memory = new ByteMemoryStub(Numbers.Strategy.LITTLE_ENDIAN);
    private final Context8080Impl bus = new Context8080Impl();
    private EmulatorEngine engine;

    @Before
    public void setUp() {
        memory.setMemory(new byte[0x10000]);
        engine = new EmulatorEngine(memory, bus);
        bus.setCpu(engine);
        bus.setBusCaptureEnabled(true);
    }

    @Test
    public void manualMemoryAccessMovesTheInstructionPointerAndWraps() throws Exception {
        memory.write(0xFFFF, (byte) 0x3E);
        bus.examine(0xFFFF);
        assertEquals(0xFFFF, bus.getInstructionLocation());
        assertBus(0xFFFF, 0x3E, MEMR);

        bus.deposit(bus.getInstructionLocation() + 1, 0x76);
        assertEquals(0, bus.getInstructionLocation());
        assertEquals(0x76, memory.read(0).intValue());
        assertBus(0, 0x76, WO);

        engine.step();
        assertBus(0, 0x76, M1, HLTA);
    }

    @Test
    public void tracksFetchIoAndStackTransfersWithTheirBusValues() throws Exception {
        // EI; IN FFh; OUT 10h; PUSH PSW
        memory.write(0, new Byte[]{(byte) 0xFB, (byte) 0xDB, (byte) 0xFF,
                (byte) 0xD3, 0x10, (byte) 0xF5});
        engine.SP = 0x200;
        engine.step();
        assertBus(0, 0xFB, MEMR, M1, INTE);
        engine.step();
        assertBus(0xFFFF, 0xFF, INP, INTE);
        engine.step();
        assertBus(0x1010, 0xFF, OUT, WO);
        engine.step();
        assertBus(0x1FF, 0xFF, STACK, WO);
    }

    @Test
    public void protectBlocksPanelAndGuestWritesUntilUnprotected() throws Exception {
        // STA 1234h
        memory.write(0, new Byte[]{0x32, 0x34, 0x12});
        engine.regs[EmulatorEngine.REG_A] = 0x5A;
        bus.setWriteProtected(true);
        assertThrows(IllegalStateException.class, () -> bus.deposit(0x1234, 0x5A));
        engine.step();
        assertEquals(0, memory.read(0x1234).intValue());
        assertBus(0x1234, 0x5A, PROT, WO);

        bus.setWriteProtected(false);
        bus.examine(0);
        engine.step();
        assertEquals(0x5A, memory.read(0x1234).intValue());
        assertFalse(bus.sample().isAsserted(PROT));
    }

    private void assertBus(int address, int data, Signal... signals) {
        Sample sample = bus.sample();
        assertEquals(address, sample.address);
        assertEquals(data, sample.data);
        for (Signal signal : signals) assertTrue(signal.name(), sample.isAsserted(signal));
    }
}
