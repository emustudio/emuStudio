/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086;

import net.emustudio.emulib.io.IntelHEX;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class RunnerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testOutputOption() throws IOException {
        Path source = Files.writeString(folder.getRoot().toPath().resolve("source.txt"), "org 100h\nnop\n");
        Path output = folder.getRoot().toPath().resolve("out.hex");

        assertEquals(0, Runner.run("--output", output.toString(), source.toString()));
        assertEquals(Map.of(0x100, (byte) 0x90), IntelHEX.parse(output).getCode());
    }

    @Test
    public void testDefaultOutputReplacesExtension() throws IOException {
        Path source = Files.writeString(folder.getRoot().toPath().resolve("program.asm"), "hlt\n");

        assertEquals(0, Runner.run(source.toString()));
        assertEquals(Map.of(0, (byte) 0xf4), IntelHEX.parse(source.resolveSibling("program.hex")).getCode());
    }

    @Test
    public void testStandardLibraryIsSearched() throws IOException {
        Path home = folder.newFolder("home").toPath();
        Files.createDirectories(home.resolve("stdlib/8086"));
        Files.writeString(home.resolve("stdlib/8086/one.inc"), "db 1\n");
        Path source = Files.writeString(folder.getRoot().toPath().resolve("lib.asm"), "include 8086/one.inc\n");

        String previous = System.setProperty("emustudio.home", home.toString());
        try {
            assertEquals(0, Runner.run(source.toString()));
        } finally {
            if (previous == null) {
                System.clearProperty("emustudio.home");
            } else {
                System.setProperty("emustudio.home", previous);
            }
        }
        assertEquals(Map.of(0, (byte) 1), IntelHEX.parse(source.resolveSibling("lib.hex")).getCode());
    }

    @Test
    public void testCompileErrorFails() throws IOException {
        Path source = Files.writeString(folder.getRoot().toPath().resolve("wrong.asm"), "jmp nowhere\n");

        assertEquals(1, Runner.run(source.toString()));
        assertFalse(Files.exists(source.resolveSibling("wrong.hex")));
    }
}
