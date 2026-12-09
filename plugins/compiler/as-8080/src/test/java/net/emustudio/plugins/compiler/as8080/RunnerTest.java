/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080;

import net.emustudio.emulib.io.IntelHEX;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class RunnerTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static int run(String... args) {
        return Runner.run(args);
    }

    @Test
    public void testCommandLine() throws Exception {
        File sourceFile = folder.newFile();
        Files.write(sourceFile.toPath(), "mov a,b".getBytes(), StandardOpenOption.WRITE);
        File outputFile = folder.newFile();

        assertEquals(0, run("--output", outputFile.getPath(), sourceFile.getPath()));

        List<String> lines = Files.readAllLines(outputFile.toPath());

        assertEquals(2, lines.size());
        assertEquals(":010000007887", lines.get(0));
        assertEquals(":00000001FF", lines.get(1));
    }

    @Test
    public void testCommandLinePrintHelp() {
        assertEquals(0, run("--help"));
    }

    @Test
    public void testCommandLineNonexistantSourceFileDoesNotThrow() {
        assertEquals(1, run("slfjkdf"));
    }

    @Test
    public void testCommandLinePrintVersion() {
        assertEquals(0, run("--version"));
    }

    @Test
    public void includeOptionsControlSearchPrecedenceAndSourceFallback() throws Exception {
        Path input = folder.newFile("program.asm").toPath();
        Path first = folder.newFolder("first").toPath();
        Path last = folder.newFolder("last").toPath();
        Path output = input.resolveSibling("program.hex");
        Files.write(input.resolveSibling("bytes.bin"), new byte[]{3});
        Files.write(first.resolve("bytes.bin"), new byte[]{5});
        Files.write(last.resolve("bytes.bin"), new byte[]{7});
        Files.writeString(last.resolve("part.inc"), "db 11");
        Files.writeString(input, "incbin \"bytes.bin\"\nincbin <bytes.bin>\ndup 1\ninclude \"part.inc\"\nedup");

        int status = Runner.run(new String[]{"--inc=", first.toString(), "-I", last.toString(), "-o", output.toString(), input.toString()});

        assertEquals(0, status);
        assertEquals(List.of((byte) 3, (byte) 7, (byte) 11), List.copyOf(IntelHEX.parse(output).getCode().values()));
    }
}
