/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.ssem;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RunnerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testCommandLine() throws Exception {
        File sourceFile = folder.newFile();
        Files.writeString(sourceFile.toPath(), "0 sto 22\n", StandardCharsets.UTF_8);
        File outputFile = folder.newFile("out.bssem");

        assertEquals(0, Runner.run("--output", outputFile.getPath(), sourceFile.getPath()));

        byte[] bytes = Files.readAllBytes(outputFile.toPath());

        // 32 words of 32 bits + 4 bytes for startLine
        byte[] expected = new byte[33 * 4];
        expected[4] = 0x68;
        expected[5] = 0x6;
        assertArrayEquals(expected, bytes);
    }

    @Test
    public void testDefaultOutputReplacesExtension() throws Exception {
        Path source = folder.getRoot().toPath().resolve("program.ssem");
        Files.writeString(source, "01 stp\n", StandardCharsets.UTF_8);

        assertEquals(0, Runner.run(source.toString()));

        assertTrue(Files.exists(folder.getRoot().toPath().resolve("program.bssem")));
    }

    @Test
    public void testCommandLinePrintHelp() {
        assertEquals(0, Runner.run("--help"));
    }

    @Test
    public void testNonexistentSourceFileFails() {
        assertEquals(1, Runner.run(folder.getRoot().toPath().resolve("missing.ssem").toString()));
    }

    @Test
    public void testCompileErrorFails() throws Exception {
        Path source = folder.getRoot().toPath().resolve("wrong.ssem");
        Files.writeString(source, "01 ldn\n", StandardCharsets.UTF_8);

        assertEquals(1, Runner.run(source.toString()));
    }

    @Test
    public void testCommandLinePrintVersion() {
        assertEquals(0, Runner.run("--version"));
    }
}
