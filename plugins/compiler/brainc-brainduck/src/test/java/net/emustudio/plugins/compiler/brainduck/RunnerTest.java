/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.brainduck;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RunnerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testCommandLine() throws Exception {
        File sourceFile = folder.newFile();
        Files.writeString(sourceFile.toPath(), ">>", StandardCharsets.UTF_8);
        File outputFile = folder.newFile("out.hex");

        assertEquals(0, Runner.run("--output", outputFile.getPath(), sourceFile.getPath()));

        List<String> lines = Files.readAllLines(outputFile.toPath());
        assertEquals(List.of(":03000000010100FB", ":00000001FF"), lines);
    }

    @Test
    public void testDefaultOutputReplacesExtension() throws Exception {
        Path source = folder.getRoot().toPath().resolve("program.b");
        Files.writeString(source, "+.", StandardCharsets.UTF_8);

        assertEquals(0, Runner.run(source.toString()));

        assertTrue(Files.exists(folder.getRoot().toPath().resolve("program.hex")));
    }

    @Test
    public void testCommandLinePrintHelp() {
        assertEquals(0, Runner.run("--help"));
    }

    @Test
    public void testNonexistentSourceFileFails() {
        assertEquals(1, Runner.run(folder.getRoot().toPath().resolve("missing.b").toString()));
    }

    @Test
    public void testCommandLinePrintVersion() {
        assertEquals(0, Runner.run("--version"));
    }
}
