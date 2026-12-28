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
package net.emustudio.plugins.compiler.as8080;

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
        Files.writeString(sourceFile.toPath(), "mov a,b", StandardCharsets.UTF_8);
        File outputFile = folder.newFile("out.hex");

        assertEquals(0, Runner.run("--output", outputFile.getPath(), sourceFile.getPath()));

        List<String> lines = Files.readAllLines(outputFile.toPath());

        assertEquals(2, lines.size());
        assertEquals(":010000007887", lines.get(0));
        assertEquals(":00000001FF", lines.get(1));
    }

    @Test
    public void testDefaultOutputReplacesExtension() throws Exception {
        Path source = folder.getRoot().toPath().resolve("program.asm");
        Files.writeString(source, "mov a,b\n", StandardCharsets.UTF_8);

        assertEquals(0, Runner.run(source.toString()));

        assertTrue(Files.exists(folder.getRoot().toPath().resolve("program.hex")));
    }

    @Test
    public void testCommandLinePrintHelp() {
        assertEquals(0, Runner.run("--help"));
    }

    @Test
    public void testNonexistentSourceFileFails() {
        assertEquals(1, Runner.run(folder.getRoot().toPath().resolve("missing.asm").toString()));
    }

    @Test
    public void testCompileErrorFails() throws Exception {
        Path source = folder.getRoot().toPath().resolve("wrong.asm");
        Files.writeString(source, "mov a,\n", StandardCharsets.UTF_8);

        assertEquals(1, Runner.run(source.toString()));
    }

    @Test
    public void testCommandLinePrintVersion() {
        assertEquals(0, Runner.run("--version"));
    }
}
