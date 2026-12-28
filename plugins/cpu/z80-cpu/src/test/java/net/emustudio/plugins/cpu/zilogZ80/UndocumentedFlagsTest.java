/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80;

import org.junit.After;
import org.junit.Test;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static net.emustudio.plugins.cpu.zilogZ80.EmulatorEngine.*;
import static org.junit.Assert.assertEquals;

public class UndocumentedFlagsTest {
    private static final int PROGRAM = 0x8000;
    private static final int FLAG_XY = FLAG_X | FLAG_Y;

    private final CpuFixture fixture = new CpuFixture();
    private final EmulatorEngine engine = fixture.cpu.getEngine();

    public UndocumentedFlagsTest() throws Exception {
    }

    @After
    public void tearDown() {
        fixture.cpu.destroy();
    }

    @Test
    public void testRegisterQGetsFlagsOfInstructionsWhichChangeThem() throws Exception {
        assertQ(0xD6, 1); // SUB n
        for (int prefix : new int[]{0xDD, 0xFD}) {
            assertQ(prefix, 0x09); // ADD IX,BC
            assertQ(prefix, 0x34, 1); // INC (IX+1)
            assertQ(prefix, 0x35, 1); // DEC (IX+1)
            for (int opcode = 0x86; opcode < 0xC0; opcode += 8) { // ADD A,(IX+1) - CP (IX+1)
                assertQ(prefix, opcode, 1);
            }
            for (int opcode = 0; opcode < 0x80; opcode++) { // rotations, shifts and BIT
                assertQ(prefix, 0xCB, 1, opcode);
            }
        }
        for (int opcode : new int[]{0xB0, 0xB1, 0xB2, 0xB3, 0xB8, 0xB9, 0xBA, 0xBB}) { // repeated blocks
            assertQ(0xED, opcode);
            assertEquals(PROGRAM, engine.PC);
        }
    }

    @Test
    public void testRegisterQIsClearedByOtherInstructions() throws Exception {
        for (int[] program : new int[][]{{0x00}, {0xDD, 0xCB, 1, 0x86}, {0xDD, 0xCB, 1, 0xC6}, {0xDD, 0x7E, 1}}) {
            step(program);
            assertEquals(0, engine.Q);
        }
    }

    @Test
    public void testIndexedBitTestCopiesFlagsFromHighByteOfAddress() throws Exception {
        for (int[] indexAndAddress : new int[][]{{0x1FFF, 0x2000}, {0x27FF, 0x2800}, {0xFFFF, 0}, {0x4728, 0x4729}}) {
            for (int bit = 0; bit < 8; bit++) {
                fixture.setProgram(PROGRAM, 0xDD, 0xCB, 1, 0x46 | bit << 3);
                fixture.cpu.reset(PROGRAM);
                engine.IX = indexAndAddress[0];
                engine.step();
                assertEquals((indexAndAddress[1] >>> 8) & FLAG_XY, engine.flags & FLAG_XY);
            }
        }
    }

    @Test
    public void testIndexedBitInstructionIncrementsRTwice() throws Exception {
        step(0xDD, 0xCB, 1, 0x46);
        assertEquals(2, engine.R);
        step(0xDD, 0xFD, 0xCB, 1, 0x46);
        assertEquals(3, engine.R);
    }

    private void assertQ(int... program) throws Exception {
        step(program);
        assertEquals(IntStream.of(program).mapToObj(Integer::toHexString).collect(Collectors.joining(" ")), engine.flags,
                engine.Q);
    }

    private void step(int... program) throws Exception {
        fixture.setProgram(PROGRAM, program);
        fixture.cpu.reset(PROGRAM);
        engine.regs[REG_A] = 0xA9; // not found in the memory
        engine.regs[REG_B] = 3;
        engine.regs[REG_H] = 0x70;
        engine.regs[REG_D] = 0x60;
        engine.flags = FLAG_X | FLAG_C;
        engine.step();
    }
}
