/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80;

import org.junit.After;
import org.junit.Test;

import static net.emustudio.plugins.cpu.zilogZ80.EmulatorEngine.*;
import static org.junit.Assert.assertEquals;

/**
 * MEMPTR is visible in flags X and Y after BIT n, (HL).
 */
public class MemptrTest {
    private static final int INI = 0xA2;
    private static final int IND = 0xAA;
    private static final int INIR = 0xB2;
    private static final int INDR = 0xBA;
    private static final int OTIR = 0xB3;
    private static final int OTDR = 0xBB;

    private final CpuFixture fixture = new CpuFixture();
    private final EmulatorEngine engine = fixture.cpu.getEngine();

    public MemptrTest() throws Exception {
    }

    @After
    public void tearDown() {
        fixture.cpu.destroy();
    }

    @Test
    public void testLoadAccumulatorFromBC() throws Exception {
        for (int address : new int[]{0x15FD, 0xFFFF}) {
            fixture.setProgram(0x8000, 0x0A);
            fixture.cpu.reset(0x8000);
            engine.regs[REG_B] = address >>> 8;
            engine.regs[REG_C] = address & 0xFF;
            engine.step();

            assertEquals((address + 1) & 0xFFFF, engine.memptr);
        }
    }

    @Test
    public void testBlockInputUsesOriginalBC() throws Exception {
        assertEquals(0x2280, memptrAfter(INI, 0x22, 0x8000));
        assertEquals(0x227E, memptrAfter(IND, 0x22, 0x8000));
        assertEquals(0x0180, memptrAfter(INIR, 1, 0x8000));
        assertEquals(0x017E, memptrAfter(INDR, 1, 0x8000));
    }

    @Test
    public void testRepeatedBlockInstructionUsesItsAddress() throws Exception {
        for (int opcode : new int[]{INIR, INDR, OTIR, OTDR}) {
            assertEquals(0x3EFF, memptrAfter(opcode, 0x10, 0x3EFE));
            assertEquals(0x3EFE, engine.PC);
        }
    }

    @Test
    public void testLoadIndexRegisterFromMemory() throws Exception {
        for (int prefix : new int[]{0xDD, 0xFD}) {
            fixture.setProgram(0x8000, prefix, 0x2A, 0x34, 0x12);
            fixture.cpu.reset(0x8000);
            engine.step();
            assertEquals(0x1235, engine.memptr);
        }
    }

    private int memptrAfter(int opcode, int b, int address) throws Exception {
        fixture.setProgram(address, 0xED, opcode);
        fixture.cpu.reset(address);
        engine.regs[REG_B] = b;
        engine.regs[REG_C] = 0x7F;
        engine.regs[REG_H] = 0xCA;
        engine.step();
        return engine.memptr;
    }
}
