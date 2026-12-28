/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.Optional;

import static org.junit.Assert.assertEquals;

public class IncludePathTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testPathIsRelativeToTheEditedFileNotTheWorkingDirectory() {
        Path edited = folder.getRoot().toPath().resolve("programs/games/main.asm");
        Path expected = folder.getRoot().toPath().resolve("programs/games/lib/io.asm");

        assertEquals(Optional.of(expected), IncludePath.resolve(edited, "\"lib/io.asm\""));
        assertEquals(Optional.of(expected), IncludePath.resolve(edited, "'lib/io.asm'"));
        assertEquals(Optional.of(expected), IncludePath.resolve(edited, "<lib/io.asm>"));
        assertEquals(Optional.of(expected), IncludePath.resolve(edited, "lib/io.asm"));
    }

    @Test
    public void testBackslashSeparatesDirectoriesOnEverySystem() {
        Path edited = folder.getRoot().toPath().resolve("programs/games/main.asm");

        assertEquals(Optional.of(folder.getRoot().toPath().resolve("programs/include/io.inc")),
                IncludePath.resolve(edited, "\"..\\include\\io.inc\""));
    }

    @Test
    public void testParentDirectoryIsResolved() {
        Path edited = folder.getRoot().toPath().resolve("programs/games/main.asm");

        assertEquals(Optional.of(folder.getRoot().toPath().resolve("programs/common.asm")),
                IncludePath.resolve(edited, "\"../common.asm\""));
    }

    @Test
    public void testAbsolutePathDoesNotNeedTheEditedFile() {
        Path absolute = folder.getRoot().toPath().resolve("io.asm").toAbsolutePath();

        assertEquals(Optional.of(absolute), IncludePath.resolve(null, "\"" + absolute + "\""));
    }

    @Test
    public void testRelativePathOfUnsavedFileOrEmptyPathIsNotResolved() {
        Path edited = folder.getRoot().toPath().resolve("main.asm");

        assertEquals(Optional.empty(), IncludePath.resolve(null, "\"io.asm\""));
        assertEquals(Optional.empty(), IncludePath.resolve(edited, "\"\""));
        assertEquals(Optional.empty(), IncludePath.resolve(edited, "\"io\u0000.asm\""));
    }
}
