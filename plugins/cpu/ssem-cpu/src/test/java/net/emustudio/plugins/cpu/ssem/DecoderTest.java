/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.ssem;

import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.cpu.testsuite.memory.ByteMemoryStub;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class DecoderTest {
    private final ByteMemoryStub memory = new ByteMemoryStub(Numbers.Strategy.REVERSE_BITS);
    private final DecoderImpl decoder = new DecoderImpl(memory);

    @Test
    public void testLDN() throws InvalidInstructionException {
        memory.setMemory(new short[]{0x9B, 0xE2, 0xFC, 0x3F});

        DecodedInstruction instruction = decoder.decode(0);
        assertEquals("LDN 25", instruction.getText());
        assertEquals(4, instruction.getLength());
        assertArrayEquals(new byte[]{(byte) 0x9B, (byte) 0xE2, (byte) 0xFC, 0x3F}, instruction.getOpcode());
    }

    @Test
    public void testSTO() throws InvalidInstructionException {
        memory.setMemory(new short[]{0, 0, 0, 0, 0x68, 0x06, 0x00, 0x00});

        DecodedInstruction instruction = decoder.decode(4);
        assertEquals("STO 22", instruction.getText());
        assertEquals(4, instruction.getAddress());
    }

    @Test
    public void testStopWithoutLine() throws InvalidInstructionException {
        memory.setMemory(new short[]{0x00, 0x07, 0x00, 0x00});

        assertEquals("STP", decoder.decode(0).getText());
    }

    @Test
    public void testNumberWhichIsNotInstruction() throws InvalidInstructionException {
        // The function 5 does not exist; the number is 5 + 2^13 + 2^15
        memory.setMemory(new short[]{0xA0, 0x05, 0x00, 0x00});

        assertEquals("NUM 40965", decoder.decode(0).getText());
    }
}
