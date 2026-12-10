/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.e2e;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;
import org.junit.Before;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

public class SaveDirectivesTest extends AbstractCompilerTest {
    private final List<CompilerMessage> errors = new ArrayList<>();

    @Before
    public void captureErrors() {
        compiler.addCompilerListener(message -> {
            if (message.getType() == CompilerMessage.Type.ERROR) {
                errors.add(message);
            }
        });
    }

    @Test
    public void binReadsForwardPhysicalRangesRelativeToTheEntrySource() throws Exception {
        Path source = folder.getRoot().toPath().resolve("program.asm");
        Path included = folder.newFolder("parts").toPath().resolve("exports.inc");
        Files.writeString(included, lines(
                "save bin \"boot.com\", boot_start, boot_end - boot_start",
                "save bin \"full.bin\", boot_start"));
        Files.writeString(source, lines(
                "include \"parts/exports.inc\"", "org 0200h", "boot_start: db 11h",
                "disp 100h", "db 22h", "ent", "org 0204h", "boot_end: db 44h"));

        compiler.compile(source, Optional.empty());

        assertTrue(errors.toString(), errors.isEmpty());
        assertArrayEquals(new byte[]{0x11, 0x22, 0, 0}, Files.readAllBytes(source.resolveSibling("boot.com")));
        assertArrayEquals(new byte[]{0x11, 0x22, 0, 0, 0x44}, Files.readAllBytes(source.resolveSibling("full.bin")));
        assertFalse(Files.exists(included.resolveSibling("boot.com")));
        List<Artifact> artifacts = compiledProgram().getArtifacts();
        assertEquals(List.of(source.resolveSibling("program.hex"), source.resolveSibling("boot.com").toRealPath(),
                        source.resolveSibling("full.bin").toRealPath()),
                artifacts.stream().map(Artifact::getPath).collect(Collectors.toList()));
        assertEquals(List.of("hex", "bin", "bin"), artifactExtensions(artifacts));
    }

    @Test
    public void tapeEmptyRebuildsAllFiveTapeBlockFormsInOrder() throws Exception {
        Path source = folder.getRoot().toPath().resolve("game.asm");
        Path tape = source.resolveSibling("game.tap");
        Files.writeString(source, lines(
                "SAVE TAP \"game.tap\", EMPTY",
                "save tap \"game.tap\", basic, \"LOADER\", basic, 2, 10, 1",
                "save tap \"game.tap\", code, \"GAME\", code, 2, 9000h, 1234h",
                "save tap \"game.tap\", numbers, \"NUM\", basic, 1, 'b'",
                "save tap \"game.tap\", chars, \"CHAR\", code, 1, 'm'",
                "save tap \"game.tap\", headless, bin, 1, 20h",
                "org 0200h", "basic: db 11h,22h", "code: db 33h,44h", "bin: db 55h"));
        byte[] expected = {
                0x13, 0x0, 0x0, 0x0, 0x4c, 0x4f, 0x41, 0x44, 0x45, 0x52, 0x20, 0x20, 0x20, 0x20,
                0x2, 0x0, 0xa, 0x0, 0x1, 0x0, 0x18, 0x4, 0x0, (byte) 0xff, 0x11, 0x22, (byte) 0xcc,
                0x13, 0x0, 0x0, 0x3, 0x47, 0x41, 0x4d, 0x45, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20,
                0x2, 0x0, 0x0, (byte) 0x90, 0x34, 0x12, (byte) 0xb9, 0x4, 0x0, (byte) 0xff, 0x33, 0x44, (byte) 0x88,
                0x13, 0x0, 0x0, 0x1, 0x4e, 0x55, 0x4d, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20,
                0x1, 0x0, 0x0, (byte) 0x82, 0x0, (byte) 0x80, 0x74, 0x3, 0x0, (byte) 0xff, 0x11, (byte) 0xee,
                0x13, 0x0, 0x0, 0x2, 0x43, 0x48, 0x41, 0x52, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20,
                0x1, 0x0, 0x0, (byte) 0xcd, 0x0, (byte) 0x80, 0x56, 0x3, 0x0, (byte) 0xff, 0x33, (byte) 0xcc,
                0x3, 0x0, 0x20, 0x55, 0x75
        };

        compiler.compile(source, Optional.empty());

        assertTrue(errors.toString(), errors.isEmpty());
        assertArrayEquals(expected, Files.readAllBytes(tape));

        compiler.compile(source, Optional.empty());

        assertTrue(errors.toString(), errors.isEmpty());
        assertArrayEquals(expected, Files.readAllBytes(tape));
    }

    @Test
    public void appendingPreservesTheExistingTapeAndUsesEachMacroIteration() throws Exception {
        Path source = folder.getRoot().toPath().resolve("program.asm");
        Path tape = source.resolveSibling("parts.tap");
        Files.write(tape, new byte[]{3, 0, 0x20, 0x30, 0x10});
        Files.writeString(source, lines(
                "if 0", "save tap \"ignored.tap\", nonsense", "endif",
                "savePart macro slot", "save tap \"parts.tap\", headless, stream + slot, 1, slot", "endm",
                "dup 2, iteration", "savePart iteration", "edup",
                "org 0200h", "stream: db 41h,42h"));

        compiler.compile(source, Optional.empty());

        assertTrue(errors.toString(), errors.isEmpty());
        assertArrayEquals(new byte[]{3, 0, 0x20, 0x30, 0x10, 3, 0, 0, 0x41, 0x41, 3, 0, 1, 0x42, 0x43},
                Files.readAllBytes(tape));
        assertFalse(Files.exists(source.resolveSibling("ignored.tap")));
        List<Artifact> artifacts = compiledProgram().getArtifacts();
        assertEquals(List.of(source.resolveSibling("program.hex"), tape.toRealPath()),
                artifacts.stream().map(Artifact::getPath).collect(Collectors.toList()));
        assertEquals(List.of("hex", "tap"), artifactExtensions(artifacts));
    }

    @Test
    public void missingPhysicalTapeBytesLeaveTheExistingFileIntact() throws Exception {
        Path source = folder.getRoot().toPath().resolve("program.asm");
        Path tape = source.resolveSibling("game.tap");
        byte[] existingTape = {3, 0, 0x20, 0x30, 0x10};
        Files.write(tape, existingTape);
        Files.writeString(source, lines(
                "save tap \"game.tap\", empty", "save tap \"game.tap\", code, \"BAD\", 0200h, 3",
                "org 0200h", "db 1", "org 0202h", "db 3"));

        assertThrows(CompileException.class, () -> compiler.compile(source, Optional.empty()));

        assertEquals(1, errors.size());
        assertTrue(errors.toString(), errors.get(0).getMessage().contains("missing physical bytes"));
        assertEquals(2, errors.get(0).getPosition().orElseThrow().line);
        assertArrayEquals(existingTape, Files.readAllBytes(tape));
        assertFalse(Files.exists(source.resolveSibling("program.hex")));
    }

    @Test
    public void saveCannotOverwriteThePrimaryOutput() throws Exception {
        Path source = folder.getRoot().toPath().resolve("program.asm");
        Path output = source.resolveSibling("program.hex");
        byte[] previousOutput = {1, 2, 3};
        Files.write(output, previousOutput);
        Files.writeString(source, lines("save bin \"program.hex\", 0", "db 9"));

        assertThrows(CompileException.class, () -> compiler.compile(source, Optional.empty()));

        assertEquals(1, errors.size());
        assertTrue(errors.toString(), errors.get(0).getMessage().contains("also names the compiler output"));
        assertArrayEquals(previousOutput, Files.readAllBytes(output));
    }

    private static List<String> artifactExtensions(List<Artifact> artifacts) {
        return artifacts.stream().map(artifact -> artifact.getFormat().getExtensions().get(0))
                .collect(Collectors.toList());
    }

    private static String lines(String... source) {
        return String.join("\n", source);
    }
}
