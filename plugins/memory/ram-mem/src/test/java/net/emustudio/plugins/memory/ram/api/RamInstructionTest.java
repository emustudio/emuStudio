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
package net.emustudio.plugins.memory.ram.api;

import org.junit.Test;

import static net.emustudio.plugins.memory.ram.api.RamInstruction.Direction.CONSTANT;
import static net.emustudio.plugins.memory.ram.api.RamInstruction.Direction.DIRECT;
import static net.emustudio.plugins.memory.ram.api.RamInstruction.Direction.INDIRECT;
import static net.emustudio.plugins.memory.ram.api.RamInstruction.Opcode.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class RamInstructionTest {

    @Test
    public void testToStringLooksLikeSource() {
        assertEquals("load =5", RamInstruction.of(LOAD, CONSTANT, RamValue.number(5)).toString());
        assertEquals("write ='ab'", RamInstruction.of(WRITE, CONSTANT, RamValue.string("ab")).toString());
        assertEquals("store *2", RamInstruction.of(STORE, INDIRECT, RamValue.number(2)).toString());
        assertEquals("read 1", RamInstruction.of(READ, DIRECT, RamValue.number(1)).toString());
        assertEquals("jgtz loop", RamInstruction.jump(JGTZ, new RamLabel(3, "loop")).toString());
        assertEquals("halt", RamInstruction.halt().toString());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testStoreToConstantIsRejected() {
        RamInstruction.of(STORE, CONSTANT, RamValue.number(1));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testReadToConstantIsRejected() {
        RamInstruction.of(READ, CONSTANT, RamValue.number(1));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testNegativeRegisterIsRejected() {
        RamInstruction.of(LOAD, DIRECT, RamValue.number(-1));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testStringRegisterIsRejected() {
        RamInstruction.of(ADD, INDIRECT, RamValue.string("r"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testJumpNeedsLabel() {
        RamInstruction.of(JMP, DIRECT, RamValue.number(1));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testOnlyJumpsHaveLabels() {
        RamInstruction.jump(ADD, new RamLabel(0, "x"));
    }

    @Test
    public void testStringConstantIsAllowed() {
        RamInstruction instruction = RamInstruction.of(LOAD, CONSTANT, RamValue.string("x"));
        assertEquals(RamValue.string("x"), instruction.getOperand().orElseThrow());
        assertFalse(instruction.getLabel().isPresent());
    }
}
