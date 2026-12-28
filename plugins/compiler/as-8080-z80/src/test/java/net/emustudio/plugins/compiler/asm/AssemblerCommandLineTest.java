/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.plugins.compiler.asm.i8080.Assembler8080;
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

public class AssemblerCommandLineTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testDefaultOutputReplacesExtension() throws Exception {
        Path source = folder.getRoot().toPath().resolve("program.asm");
        Files.writeString(source, "mov a,b\n", StandardCharsets.UTF_8);

        assertEquals(0, run(source.toString()));

        assertTrue(Files.exists(folder.getRoot().toPath().resolve("program.hex")));
    }

    @Test
    public void testCommandLinePrintHelp() {
        assertEquals(0, run("--help"));
    }

    @Test
    public void testNonexistentSourceFileFails() {
        assertEquals(1, run(folder.getRoot().toPath().resolve("missing.asm").toString()));
    }

    @Test
    public void testArgumentsAfterSourceFileFail() throws Exception {
        Path source = folder.getRoot().toPath().resolve("program.asm");
        Files.writeString(source, "mov a,b\n", StandardCharsets.UTF_8);

        assertEquals(1, run(source.toString(), "-o", source.resolveSibling("out.hex").toString()));

        assertFalse(Files.exists(source.resolveSibling("program.hex")));
    }

    @Test
    public void testAnnotationWithoutSourcePositionCanBeLabel() {
        Annotation label = new CommandLineApplication().getAnnotations().add(0, 1, Annotations.Kind.LABEL, "start");

        assertEquals("start", label.getText());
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

        int status = run("--inc=", first.toString(), "-I", last.toString(), "-o", output.toString(), input.toString());

        assertEquals(0, status);
        assertEquals(List.of((byte) 3, (byte) 7, (byte) 11), List.copyOf(IntelHEX.parse(output).getCode().values()));
    }

    private static int run(String... args) {
        return AssemblerCommandLine.run("as-8080", new Assembler8080(0L, new CommandLineApplication(),
                CommandLineApplication.NO_SETTINGS), args);
    }
}
