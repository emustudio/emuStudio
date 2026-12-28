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

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static net.emustudio.plugins.memory.ram.api.RamInstruction.Direction.CONSTANT;
import static net.emustudio.plugins.memory.ram.api.RamInstruction.Direction.DIRECT;
import static net.emustudio.plugins.memory.ram.api.RamInstruction.Direction.INDIRECT;
import static net.emustudio.plugins.memory.ram.api.RamInstruction.Opcode.*;
import static org.junit.Assert.assertEquals;

public class RamProgramTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    static RamProgram sample() {
        RamLabel loop = new RamLabel(1, "loop");
        return new RamProgram(List.of(
                RamInstruction.of(READ, DIRECT, RamValue.number(1)),
                RamInstruction.of(LOAD, INDIRECT, RamValue.number(1)),
                RamInstruction.of(WRITE, CONSTANT, RamValue.string("done")),
                RamInstruction.jump(JZ, loop),
                RamInstruction.halt()
        ), List.of(loop, new RamLabel(4, "end")), List.of(RamValue.number(-8), RamValue.string("x y")));
    }

    @Test
    public void testImageKeepsTheProgram() throws IOException {
        Path file = folder.getRoot().toPath().resolve("program.bram");
        RamProgram program = sample();

        program.save(file);

        assertEquals(program, RamProgram.load(file));
    }

    @Test(expected = IOException.class)
    public void testOtherFileIsRejected() throws IOException {
        Path file = folder.getRoot().toPath().resolve("program.bram");
        Files.writeString(file, "load =1\nhalt\n");

        RamProgram.load(file);
    }

    @Test(expected = IOException.class)
    public void testIncompleteImageIsRejected() throws IOException {
        Path file = folder.getRoot().toPath().resolve("program.bram");
        sample().save(file);
        byte[] content = Files.readAllBytes(file);
        Files.write(file, java.util.Arrays.copyOf(content, content.length - 3));

        RamProgram.load(file);
    }
}
