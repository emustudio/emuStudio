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
package net.emustudio.plugins.memory.ram;

import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamLabel;
import net.emustudio.plugins.memory.ram.api.RamMemoryContext;
import net.emustudio.plugins.memory.ram.api.RamProgram;
import net.emustudio.plugins.memory.ram.api.RamValue;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static net.emustudio.plugins.memory.ram.api.RamInstruction.Direction.CONSTANT;
import static net.emustudio.plugins.memory.ram.api.RamInstruction.Opcode.LOAD;
import static net.emustudio.plugins.memory.ram.api.RamInstruction.Opcode.WRITE;
import static org.junit.Assert.*;

public class MemoryContextImplTest {
    private static final RamInstruction LOAD_1 = RamInstruction.of(LOAD, CONSTANT, RamValue.number(1));
    private static final RamInstruction WRITE_X = RamInstruction.of(WRITE, CONSTANT, RamValue.string("x"));

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final MemoryContextImpl memory = new MemoryContextImpl();

    private RamProgram program() {
        return new RamProgram(List.of(LOAD_1, WRITE_X, RamInstruction.halt()), List.of(new RamLabel(1, "out")),
                List.of(RamValue.number(5)));
    }

    @Test
    public void testCellsHoldInstructions() {
        assertEquals(RamInstruction.class, memory.getCellType());
        assertNull(memory.read(0));

        memory.write(3, LOAD_1);

        assertSame(LOAD_1, memory.read(3));
        assertSame(LOAD_1, memory.peek(3));
        assertArrayEquals(new RamInstruction[]{null, LOAD_1, null}, memory.read(2, 3));
        assertEquals(4, memory.getUsedSize());
    }

    @Test
    public void testWriteNotifiesTheChangedRange() {
        List<String> changes = new ArrayList<>();
        memory.addMemoryListener((from, to) -> changes.add(from + "-" + to));

        memory.write(2, new RamInstruction[]{LOAD_1, WRITE_X});
        memory.read(2);
        memory.peek(3);

        assertEquals(List.of("2-3"), changes);
    }

    @Test(expected = IndexOutOfBoundsException.class)
    public void testReadOutOfMemoryFails() {
        memory.read(RamMemoryContext.SIZE);
    }

    @Test(expected = IndexOutOfBoundsException.class)
    public void testWriteOverTheEndFails() {
        memory.write(RamMemoryContext.SIZE - 1, new RamInstruction[]{LOAD_1, LOAD_1});
    }

    @Test(expected = IndexOutOfBoundsException.class)
    public void testNegativeAddressFails() {
        memory.peek(-1);
    }

    @Test
    public void testLoadReplacesTheContent() throws IOException {
        memory.write(10, LOAD_1);
        List<String> changes = new ArrayList<>();
        memory.addMemoryListener((from, to) -> changes.add(from + "-" + to));

        memory.load(program());

        assertNull(memory.read(10));
        assertSame(WRITE_X, memory.read(1));
        assertEquals(3, memory.getUsedSize());
        assertEquals(Optional.of(new RamLabel(1, "out")), memory.getLabel(1));
        assertEquals(Optional.empty(), memory.getLabel(0));
        assertEquals(List.of(RamValue.number(5)), memory.getInputs());
        assertEquals(List.of("0-10"), changes);
    }

    @Test
    public void testClearForgetsEverything() throws IOException {
        memory.load(program());

        memory.clear();

        assertNull(memory.read(0));
        assertEquals(0, memory.getUsedSize());
        assertTrue(memory.getInputs().isEmpty());
        assertFalse(memory.getLabel(1).isPresent());
    }

    @Test
    public void testUsedSizeShrinksWhenLastInstructionIsRemoved() {
        memory.write(0, LOAD_1);
        memory.write(5, LOAD_1);

        memory.write(5, (RamInstruction) null);

        assertEquals(1, memory.getUsedSize());
    }

    @Test
    public void testToProgramReturnsLoadedProgram() throws IOException {
        memory.load(program());

        assertEquals(program(), memory.toProgram());
    }

    @Test(expected = IOException.class)
    public void testToProgramFailsWithGaps() throws IOException {
        memory.write(0, LOAD_1);
        memory.write(2, LOAD_1);

        memory.toProgram();
    }

    @Test
    public void testDumpTextHasAddressesLabelsAndInstructions() throws IOException {
        memory.load(program());
        Path file = folder.getRoot().toPath().resolve("dump.txt");

        memory.dumpText(file);

        assertEquals(List.of("00000                  load =1", "00001  out:            write ='x'", "00002                  halt"),
                Files.readAllLines(file));
    }
}
