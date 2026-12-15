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
import static org.junit.Assert.assertThrows;

public class DesktopWorkspaceTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void firstLaunchCopiesExamplesAndMediaWithTheirNotices() throws IOException {
        Path originals = temporaryFolder.newFolder("install").toPath();
        Path workspace = temporaryFolder.newFolder("Documents").toPath().resolve("emuStudio");
        Path examples = Files.createDirectories(originals.resolve("examples/altair8800"));
        Path media = Files.createDirectories(originals.resolve("media/altair8800"));
        byte[] diskImage = {0, 1, (byte) 0xFF};
        Files.writeString(examples.resolve("README"), "Assembly instructions");
        Files.writeString(examples.resolve("counter.asm"), "INR A");
        Files.writeString(media.resolve("LICENSE"), "Redistribution notice");
        Files.write(media.resolve("boot.dsk"), diskImage);

        DesktopWorkspace.seedWorkspace(originals, workspace);

        assertEquals("Assembly instructions", Files.readString(workspace.resolve("examples/altair8800/README")));
        assertEquals("INR A", Files.readString(workspace.resolve("examples/altair8800/counter.asm")));
        assertEquals("Redistribution notice", Files.readString(workspace.resolve("media/altair8800/LICENSE")));
        assertArrayEquals(diskImage, Files.readAllBytes(workspace.resolve("media/altair8800/boot.dsk")));
    }

    @Test
    public void upgradesKeepEditedAndRemovedWorkspaceFiles() throws IOException {
        Path originals = temporaryFolder.newFolder("install").toPath();
        Path workspace = temporaryFolder.newFolder("Documents").toPath().resolve("emuStudio");
        Path bundledProgram = Files.createDirectories(originals.resolve("examples")).resolve("counter.asm");
        Path bundledDisk = Files.createDirectories(originals.resolve("media")).resolve("boot.dsk");
        Path editableProgram = workspace.resolve("examples/counter.asm");
        Path editableDisk = workspace.resolve("media/boot.dsk");
        Files.writeString(bundledProgram, "INR A");
        Files.write(bundledDisk, new byte[]{1, 2});
        DesktopWorkspace.seedWorkspace(originals, workspace);
        Files.writeString(editableProgram, "INR B");
        Files.delete(editableDisk);

        Files.writeString(bundledProgram, "INR C");
        DesktopWorkspace.seedWorkspace(originals, workspace);

        assertEquals("INR B", Files.readString(editableProgram));
        assertEquals("INR C", Files.readString(bundledProgram));
        assertFalse(Files.exists(editableDisk));
        assertArrayEquals(new byte[]{1, 2}, Files.readAllBytes(bundledDisk));
    }

    @Test
    public void retryCopiesMissingTreesAndKeepsAnyExistingFile() throws IOException {
        Path originals = temporaryFolder.newFolder("install").toPath();
        Path workspace = temporaryFolder.newFolder("Documents").toPath().resolve("emuStudio");
        Path examples = Files.createDirectories(originals.resolve("examples"));
        Files.writeString(examples.resolve("counter.asm"), "INR A");
        assertThrows(IOException.class, () -> DesktopWorkspace.seedWorkspace(originals, workspace));
        Path editableProgram = workspace.resolve("examples/counter.asm");
        Files.writeString(editableProgram, "INR B");
        Path media = Files.createDirectories(originals.resolve("media"));
        Files.write(media.resolve("boot.dsk"), new byte[]{1, 2});

        DesktopWorkspace.seedWorkspace(originals, workspace);

        assertEquals("INR B", Files.readString(editableProgram));
        assertArrayEquals(new byte[]{1, 2}, Files.readAllBytes(workspace.resolve("media/boot.dsk")));
    }

    @Test
    public void installedConfigurationStartsFromDefaultsAndKeepsLocalChanges() throws IOException {
        Path installation = temporaryFolder.newFolder("install").toPath();
        Path userConfig = temporaryFolder.newFolder("user-config").toPath();
        Path installedConfig = Files.createDirectories(installation.resolve("config")).resolve("Altair.toml");
        Path installedSettings = installation.resolve("emuStudio.toml");
        Path localConfig = userConfig.resolve("config/Altair.toml");
        Path localSettings = userConfig.resolve("emuStudio.toml");
        Files.writeString(installedConfig, "name = \"Altair\"");
        Files.writeString(installedSettings, "theme = \"LIGHT\"");

        DesktopWorkspace.seedConfiguration(installation, userConfig);

        assertEquals("name = \"Altair\"", Files.readString(localConfig));
        assertEquals("theme = \"LIGHT\"", Files.readString(localSettings));

        Files.delete(localConfig);
        Files.writeString(localSettings, "theme = \"DARK\"");

        DesktopWorkspace.seedConfiguration(installation, userConfig);

        assertFalse(Files.exists(localConfig));
        assertEquals("theme = \"DARK\"", Files.readString(localSettings));
        assertEquals("theme = \"LIGHT\"", Files.readString(installedSettings));
    }

    @Test
    public void cliUsesBundledConfigsUntilPrivateDefaultsAreReady() throws IOException {
        Path installation = temporaryFolder.newFolder("install").toPath();
        Path userConfig = temporaryFolder.newFolder("home").toPath().resolve("emuStudio-config");
        Path bundledConfig = Files.createDirectories(installation.resolve("config")).resolve("Altair.toml");
        Files.writeString(bundledConfig, "name = \"Altair\"");
        Files.writeString(installation.resolve("emuStudio.toml"), "theme = \"LIGHT\"");

        Path beforeFirstLaunch = DesktopWorkspace.existingConfigurationDirectory(installation, userConfig);

        assertEquals(installation, beforeFirstLaunch);
        assertFalse(Files.exists(userConfig));

        DesktopWorkspace.seedConfiguration(installation, userConfig);
        Files.writeString(userConfig.resolve("config/Altair.toml"), "name = \"My Altair\"");

        Path afterFirstLaunch = DesktopWorkspace.existingConfigurationDirectory(installation, userConfig);

        assertEquals(userConfig, afterFirstLaunch);
        assertEquals("name = \"My Altair\"", Files.readString(afterFirstLaunch.resolve("config/Altair.toml")));
    }

    @Test
    public void readsAHomeRelativeXdgDocumentsDirectoryContainingSpaces() throws IOException {
        Path home = temporaryFolder.newFolder("home").toPath();
        Path configHome = temporaryFolder.newFolder("xdg").toPath();
        Files.writeString(configHome.resolve("user-dirs.dirs"),
                "XDG_DOWNLOAD_DIR=\"$HOME/Downloads\"\nXDG_DOCUMENTS_DIR=\"$HOME/My Documents\"\n");

        Path documents = DesktopWorkspace.xdgDocumentsDirectory(home, configHome);

        assertEquals(home.resolve("My Documents"), documents);
    }

    @Test
    public void readsTheAbsoluteDocumentsDirectoryMappedByFlatpak() throws IOException {
        Path home = temporaryFolder.newFolder("home").toPath();
        Path configHome = temporaryFolder.newFolder("flatpak-config").toPath();
        Path redirectedDocuments = temporaryFolder.newFolder("redirected Documents").toPath();
        Files.writeString(configHome.resolve("user-dirs.dirs"),
                "XDG_DOCUMENTS_DIR=\"" + redirectedDocuments.toString().replace("\\", "\\\\") + "\"\n");

        Path documents = DesktopWorkspace.xdgDocumentsDirectory(home, configHome);

        assertEquals(redirectedDocuments, documents);
    }
}
