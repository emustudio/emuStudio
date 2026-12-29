/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.rasp.api;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class RaspProgramTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testImageKeepsTheProgram() throws IOException {
        Path file = folder.getRoot().toPath().resolve("program.brasp");
        RaspProgram program = new RaspProgram(Map.of(5, 4, 6, -1, 7, 18, 2000, 3),
                List.of(new RaspLabel(7, "end")), List.of(5, -3), 5);

        program.save(file);

        assertEquals(program, RaspProgram.load(file));
    }

    @Test(expected = IOException.class)
    public void testOtherFileIsRejected() throws IOException {
        Path file = folder.getRoot().toPath().resolve("program.brasp");
        Files.writeString(file, "load =1\nhalt\n");

        RaspProgram.load(file);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testAddressOutOfMemoryIsRejected() {
        new RaspProgram(Map.of(RaspMemoryContext.SIZE, 1), List.of(), List.of(), 0);
    }

    @Test
    public void testInstructionsAreFoundByCode() {
        assertEquals(RaspInstruction.LOAD_CONSTANT, RaspInstruction.fromCode(4).orElseThrow());
        assertEquals("load =4", RaspInstruction.LOAD_CONSTANT.format(4));
        assertEquals("jgtz 12", RaspInstruction.JGTZ.format(12));
        assertEquals("halt", RaspInstruction.HALT.format(0));
        assertEquals(1, RaspInstruction.HALT.getLength());
        assertEquals(2, RaspInstruction.READ.getLength());
        assertEquals(java.util.Optional.empty(), RaspInstruction.fromCode(0));
        assertEquals(java.util.Optional.empty(), RaspInstruction.fromCode(19));
    }
}
