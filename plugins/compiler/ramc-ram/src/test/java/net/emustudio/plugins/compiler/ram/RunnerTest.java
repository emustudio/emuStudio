/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.ram;

import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamProgram;
import net.emustudio.plugins.memory.ram.api.RamValue;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RunnerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testCommandLine() throws Exception {
        Path source = folder.getRoot().toPath().resolve("source.txt");
        Files.writeString(source, "READ 5\n", StandardCharsets.UTF_8);
        Path output = folder.getRoot().toPath().resolve("out.bram");

        assertEquals(0, Runner.run("--output", output.toString(), source.toString()));

        assertEquals(
                List.of(RamInstruction.of(RamInstruction.Opcode.READ, RamInstruction.Direction.DIRECT, RamValue.number(5))),
                RamProgram.load(output).getInstructions()
        );
    }

    @Test
    public void testDefaultOutputReplacesExtension() throws Exception {
        Path source = folder.getRoot().toPath().resolve("program.ram");
        Files.writeString(source, "halt\n", StandardCharsets.UTF_8);

        assertEquals(0, Runner.run(source.toString()));

        assertTrue(Files.exists(folder.getRoot().toPath().resolve("program.bram")));
    }

    @Test
    public void testCommandLinePrintHelp() {
        assertEquals(0, Runner.run("--help"));
    }

    @Test
    public void testNonexistentSourceFileFails() {
        assertEquals(1, Runner.run(folder.getRoot().toPath().resolve("missing.ram").toString()));
    }

    @Test
    public void testArgumentsAfterSourceFileFail() throws Exception {
        Path source = folder.getRoot().toPath().resolve("program.ram");
        Files.writeString(source, "halt\n", StandardCharsets.UTF_8);

        assertEquals(1, Runner.run(source.toString(), "-o", source.resolveSibling("out.bram").toString()));

        assertFalse(Files.exists(source.resolveSibling("program.bram")));
    }

    @Test
    public void testCompileErrorFails() throws Exception {
        Path source = folder.getRoot().toPath().resolve("wrong.ram");
        Files.writeString(source, "jmp nowhere\n", StandardCharsets.UTF_8);

        assertEquals(1, Runner.run(source.toString()));
    }

    @Test
    public void testCommandLinePrintVersion() {
        assertEquals(0, Runner.run("--version"));
    }
}
