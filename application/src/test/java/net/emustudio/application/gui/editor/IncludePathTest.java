/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;

public class IncludePathTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testPathIsRelativeToTheEditedFileNotTheWorkingDirectory() {
        Path edited = folder.getRoot().toPath().resolve("programs/games/main.asm");
        Path expected = folder.getRoot().toPath().resolve("programs/games/lib/io.asm");

        assertEquals(Optional.of(expected), IncludePath.resolve(edited, "\"lib/io.asm\"", List.of()));
        assertEquals(Optional.of(expected), IncludePath.resolve(edited, "'lib/io.asm'", List.of()));
        assertEquals(Optional.of(expected), IncludePath.resolve(edited, "<lib/io.asm>", List.of()));
        assertEquals(Optional.of(expected), IncludePath.resolve(edited, "lib/io.asm", List.of()));
    }

    @Test
    public void testBackslashSeparatesDirectoriesOnEverySystem() {
        Path edited = folder.getRoot().toPath().resolve("programs/games/main.asm");

        assertEquals(Optional.of(folder.getRoot().toPath().resolve("programs/include/io.inc")),
                IncludePath.resolve(edited, "\"..\\include\\io.inc\"", List.of()));
    }

    @Test
    public void testParentDirectoryIsResolved() {
        Path edited = folder.getRoot().toPath().resolve("programs/games/main.asm");

        assertEquals(Optional.of(folder.getRoot().toPath().resolve("programs/common.asm")),
                IncludePath.resolve(edited, "\"../common.asm\"", List.of()));
    }

    @Test
    public void testAbsolutePathDoesNotNeedTheEditedFile() {
        Path absolute = folder.getRoot().toPath().resolve("io.asm").toAbsolutePath();

        assertEquals(Optional.of(absolute), IncludePath.resolve(null, "\"" + absolute + "\"", List.of()));
    }

    @Test
    public void testRelativePathOfUnsavedFileOrEmptyPathIsNotResolved() {
        Path edited = folder.getRoot().toPath().resolve("main.asm");

        assertEquals(Optional.empty(), IncludePath.resolve(null, "\"io.asm\"", List.of()));
        assertEquals(Optional.empty(), IncludePath.resolve(edited, "\"\"", List.of()));
        assertEquals(Optional.empty(), IncludePath.resolve(edited, "\"io\u0000.asm\"", List.of()));
    }

    @Test
    public void testFileBesideTheEditedOneComesFirstThenSearchFoldersInOrder() throws IOException {
        Path project = folder.newFolder("project").toPath();
        Path library = folder.newFolder("stdlib").toPath();
        Path edited = Files.createDirectories(project.resolve("src")).resolve("main.asm");
        Path inProject = write(project.resolve("lib/io.inc"));
        Path inLibrary = write(library.resolve("z80/altair/putstr.inc"));
        write(library.resolve("lib/io.inc"));
        List<Path> searchFolders = List.of(project, library);

        assertEquals(Optional.of(inProject), IncludePath.resolve(edited, "\"lib/io.inc\"", searchFolders));
        assertEquals(Optional.of(inLibrary), IncludePath.resolve(edited, "\"z80/altair/putstr.inc\"", searchFolders));
        assertEquals(Optional.of(inLibrary), IncludePath.resolve(null, "\"z80/altair/putstr.inc\"", searchFolders));

        Path beside = write(project.resolve("src/lib/io.inc"));
        assertEquals(Optional.of(beside), IncludePath.resolve(edited, "\"lib/io.inc\"", searchFolders));
        assertEquals(Optional.of(inProject), IncludePath.resolve(edited, "<lib/io.inc>", searchFolders));
    }

    private static Path write(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        return Files.writeString(file, "");
    }
}
