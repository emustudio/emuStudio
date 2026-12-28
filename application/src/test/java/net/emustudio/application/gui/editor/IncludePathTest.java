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
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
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
