/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class DesktopWorkspaceTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void firstSeedCopiesNamedFoldersAndFiles() throws IOException {
        Path installation = temporaryFolder.newFolder("install").toPath();
        Path user = temporaryFolder.getRoot().toPath().resolve("user");
        Path examples = Files.createDirectories(installation.resolve("examples/altair8800"));
        byte[] diskImage = {0, 1, (byte) 0xFF};
        Files.writeString(examples.resolve("README.md"), "Assembly instructions");
        Files.write(Files.createDirectories(installation.resolve("media")).resolve("boot.dsk"), diskImage);
        Files.writeString(installation.resolve("emuStudio.toml"), "theme = \"LIGHT\"");

        DesktopWorkspace.seed(installation, user, "examples", "media", "emuStudio.toml");

        assertEquals("Assembly instructions", Files.readString(user.resolve("examples/altair8800/README.md")));
        assertArrayEquals(diskImage, Files.readAllBytes(user.resolve("media/boot.dsk")));
        assertEquals("theme = \"LIGHT\"", Files.readString(user.resolve("emuStudio.toml")));
    }

    @Test
    public void laterSeedsKeepEditedAndDeletedFiles() throws IOException {
        Path installation = temporaryFolder.newFolder("install").toPath();
        Path user = temporaryFolder.newFolder("user").toPath();
        Path bundledProgram = Files.createDirectories(installation.resolve("examples")).resolve("counter.asm");
        Path bundledDisk = installation.resolve("examples/boot.dsk");
        Files.writeString(bundledProgram, "INR A");
        Files.write(bundledDisk, new byte[]{1, 2});
        DesktopWorkspace.seed(installation, user, "examples");
        Path editedProgram = user.resolve("examples/counter.asm");
        Path deletedDisk = user.resolve("examples/boot.dsk");
        Files.writeString(editedProgram, "INR B");
        Files.delete(deletedDisk);

        Files.writeString(bundledProgram, "INR C");
        DesktopWorkspace.seed(installation, user, "examples");

        assertEquals("INR B", Files.readString(editedProgram));
        assertFalse(Files.exists(deletedDisk));
    }

    @Test
    public void readsAHomeRelativeXdgDocumentsDirectoryContainingSpaces() throws IOException {
        Path home = temporaryFolder.newFolder("home").toPath();
        Path configHome = temporaryFolder.newFolder("xdg").toPath();
        Files.writeString(configHome.resolve("user-dirs.dirs"),
                "# Written by xdg-user-dirs-update\nXDG_DOWNLOAD_DIR=\"$HOME/Downloads\"\n"
                        + "XDG_DOCUMENTS_DIR=\"$HOME/My Documents\"\n");

        assertEquals(home.resolve("My Documents"), DesktopWorkspace.xdgDocumentsDirectory(home, configHome));
    }

    @Test
    public void readsAnAbsoluteXdgDocumentsDirectoryAndFallsBackWithoutOne() throws IOException {
        Path home = temporaryFolder.newFolder("home").toPath();
        Path configHome = temporaryFolder.newFolder("xdg").toPath();
        Path documents = temporaryFolder.newFolder("redirected Documents").toPath();

        assertEquals(home.resolve("Documents"), DesktopWorkspace.xdgDocumentsDirectory(home, configHome));

        Files.writeString(configHome.resolve("user-dirs.dirs"), "XDG_DOCUMENTS_DIR=\"" + documents + "\"\n");
        assertEquals(documents, DesktopWorkspace.xdgDocumentsDirectory(home, configHome));
    }
}
