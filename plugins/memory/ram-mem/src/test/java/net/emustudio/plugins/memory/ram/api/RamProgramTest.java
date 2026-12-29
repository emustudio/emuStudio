/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
