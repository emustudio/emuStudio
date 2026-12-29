/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.rasp;

import net.emustudio.plugins.memory.rasp.api.RaspProgram;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RunnerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testCommandLine() throws Exception {
        Path source = folder.getRoot().toPath().resolve("source.txt");
        Files.writeString(source, "org 2\nREAD 5\n", StandardCharsets.UTF_8);
        Path output = folder.getRoot().toPath().resolve("out.brasp");

        assertEquals(0, Runner.run("--output", output.toString(), source.toString()));

        RaspProgram program = RaspProgram.load(output);
        assertEquals(Map.of(2, 1, 3, 5), program.getCells());
        assertEquals(2, program.getEntryPoint());
    }

    @Test
    public void testDefaultOutputReplacesExtension() throws Exception {
        Path source = folder.getRoot().toPath().resolve("program.rasp");
        Files.writeString(source, "halt\n", StandardCharsets.UTF_8);

        assertEquals(0, Runner.run(source.toString()));

        assertTrue(Files.exists(folder.getRoot().toPath().resolve("program.brasp")));
    }

    @Test
    public void testCommandLinePrintHelp() {
        assertEquals(0, Runner.run("--help"));
    }

    @Test
    public void testNonexistentSourceFileFails() {
        assertEquals(1, Runner.run(folder.getRoot().toPath().resolve("missing.rasp").toString()));
    }

    @Test
    public void testCompileErrorFails() throws Exception {
        Path source = folder.getRoot().toPath().resolve("wrong.rasp");
        Files.writeString(source, "jmp nowhere\n", StandardCharsets.UTF_8);

        assertEquals(1, Runner.run(source.toString()));
    }

    @Test
    public void testCommandLinePrintVersion() {
        assertEquals(0, Runner.run("--version"));
    }
}
