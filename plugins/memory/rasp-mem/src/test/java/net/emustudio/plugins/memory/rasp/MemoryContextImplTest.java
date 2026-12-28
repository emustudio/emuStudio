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
package net.emustudio.plugins.memory.rasp;

import net.emustudio.plugins.memory.rasp.api.RaspLabel;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;
import net.emustudio.plugins.memory.rasp.api.RaspProgram;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.*;

public class MemoryContextImplTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final MemoryContextImpl memory = new MemoryContextImpl();

    // org 2; load =7; write 0; halt
    static RaspProgram program() {
        return new RaspProgram(Map.of(2, 4, 3, 7, 4, 3, 5, 0, 6, 18), List.of(new RaspLabel(4, "out")), List.of(5, 6),
                2);
    }

    @Test
    public void testCellsAreZeroAtFirst() {
        assertEquals(Integer.class, memory.getCellType());
        assertEquals(0, (int) memory.read(RaspMemoryContext.SIZE - 1));
        assertEquals(0, memory.getUsedSize());
    }

    @Test
    public void testWriteAndRead() {
        memory.write(10, new Integer[]{1, -2});

        assertEquals(-2, (int) memory.read(11));
        assertEquals(1, (int) memory.peek(10));
        assertArrayEquals(new Integer[]{0, 1, -2, 0}, memory.read(9, 4));
        assertEquals(12, memory.getUsedSize());
    }

    @Test
    public void testWriteNotifiesTheChangedRange() {
        List<String> changes = new ArrayList<>();
        memory.addMemoryListener((from, to) -> changes.add(from + "-" + to));

        memory.write(3, 5);
        memory.write(7, new Integer[]{1, 2, 3});
        memory.read(3);

        assertEquals(List.of("3-3", "7-9"), changes);
    }

    @Test(expected = IndexOutOfBoundsException.class)
    public void testReadOutOfMemoryFails() {
        memory.read(RaspMemoryContext.SIZE);
    }

    @Test(expected = IndexOutOfBoundsException.class)
    public void testWriteOverTheEndFails() {
        memory.write(RaspMemoryContext.SIZE - 1, new Integer[]{1, 2});
    }

    @Test
    public void testLoadReplacesTheContent() {
        memory.write(20, 99);
        List<String> changes = new ArrayList<>();
        memory.addMemoryListener((from, to) -> changes.add(from + "-" + to));

        memory.load(program());

        assertEquals(0, (int) memory.read(20));
        assertEquals(4, (int) memory.read(2));
        assertEquals(7, memory.getUsedSize());
        assertEquals(2, memory.getEntryPoint());
        assertEquals(List.of(5, 6), memory.getInputs());
        assertEquals(Optional.of(new RaspLabel(4, "out")), memory.getLabel(4));
        assertEquals(List.of("0-20"), changes);
    }

    @Test
    public void testClearForgetsEverything() {
        memory.load(program());

        memory.clear();

        assertEquals(0, (int) memory.read(2));
        assertEquals(0, memory.getUsedSize());
        assertEquals(0, memory.getEntryPoint());
        assertTrue(memory.getInputs().isEmpty());
        assertFalse(memory.getLabel(4).isPresent());
    }

    @Test
    public void testToProgramKeepsEntryPointAndChangedRegisters() {
        memory.load(program());
        memory.write(0, 7);

        RaspProgram dumped = memory.toProgram();

        assertEquals(2, dumped.getEntryPoint());
        assertEquals(7, (int) dumped.getCells().get(0));
        assertFalse(dumped.getCells().containsKey(5));
        assertEquals(program().getLabels(), dumped.getLabels());
    }

    @Test
    public void testDisassemblyStartsAtEntryPoint() {
        memory.load(program());

        Disassembly disassembly = memory.disassemble();

        assertEquals(Optional.empty(), disassembly.getInstruction(0));
        assertEquals(Optional.of("load =7"), disassembly.getInstruction(2));
        assertEquals(Optional.empty(), disassembly.getInstruction(3));
        assertEquals(Optional.of("write 0"), disassembly.getInstruction(4));
        assertEquals(Optional.of("halt"), disassembly.getInstruction(6));
    }

    @Test
    public void testDumpTextShowsCellsLabelsAndInstructions() throws IOException {
        memory.load(program());
        Path file = folder.getRoot().toPath().resolve("dump.txt");

        memory.dumpText(file);

        List<String> lines = Files.readAllLines(file);
        assertEquals(7, lines.size());
        assertEquals("00002                            4  load =7", lines.get(2));
        assertEquals("00004  out:                      3  write 0", lines.get(4));
        assertEquals("00006                           18  halt", lines.get(6));
    }
}
