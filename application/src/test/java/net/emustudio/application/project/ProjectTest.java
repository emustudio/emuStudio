/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.project;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.Assert.*;

public class ProjectTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void newProjectIsNamedByItsFolderAndHasNoMain() throws IOException {
        Path folder = temp.newFolder("Game").toPath();

        Project project = Project.create(folder);

        assertEquals("Game", project.getName());
        assertEquals(Optional.empty(), project.getMain());
        assertEquals("Game", Project.open(folder.resolve(Project.FILE_NAME)).getName());
    }

    @Test
    public void creatingInAFolderWithAProjectOpensIt() throws IOException {
        Path folder = temp.newFolder().toPath();
        Files.writeString(folder.resolve(Project.FILE_NAME), "name = \"My program\"\nmain = \"src/main.asm\"\n");

        Project project = Project.create(folder);

        assertEquals("My program", project.getName());
        assertEquals(Optional.of(folder.resolve("src/main.asm")), project.getMain());
    }

    @Test
    public void settingMainKeepsUnknownFieldsAndComments() throws IOException {
        Path folder = temp.newFolder().toPath();
        Path file = Files.writeString(folder.resolve(Project.FILE_NAME),
                "# my notes\nname = \"x\"\nfuture = [1, 2]\n\n[run]\ncomputer = \"Altair\"\n");
        Project project = Project.open(file);

        project.setMain(folder.resolve("src").resolve("..").resolve("src/main.asm"));

        String saved = Files.readString(file);
        assertTrue(saved, saved.contains("main = \"src/main.asm\""));
        assertTrue(saved, saved.contains("# my notes"));
        assertTrue(saved, saved.contains("future = [1, 2]"));
        assertTrue(saved, saved.contains("computer = \"Altair\""));
        assertEquals(Optional.of(folder.resolve("src/main.asm")), Project.open(file).getMain());
    }

    @Test
    public void mainMustBeInsideTheFolder() throws IOException {
        Path folder = temp.newFolder("p").toPath();
        Project project = Project.create(folder);

        assertThrows(IllegalArgumentException.class, () -> project.setMain(folder.resolveSibling("other.asm")));
        assertThrows(IllegalArgumentException.class, () -> project.setMain(folder));
        for (String main : new String[]{"../other.asm", "", "/abs/main.asm", "a/../../x.asm", "1"}) {
            String value = main.equals("1") ? "1" : "\"" + main + "\"";
            Files.writeString(folder.resolve(Project.FILE_NAME), "main = " + value + "\n");
            IOException e = assertThrows(main, IOException.class, () -> Project.open(folder.resolve(Project.FILE_NAME)));
            assertTrue(e.getMessage(), e.getMessage().contains("\"main\""));
        }
    }

    @Test
    public void invalidTomlIsRejected() throws IOException {
        Path file = Files.writeString(temp.newFolder().toPath().resolve(Project.FILE_NAME), "name = \n");

        IOException e = assertThrows(IOException.class, () -> Project.open(file));
        assertTrue(e.getMessage(), e.getMessage().contains("not valid TOML"));
    }

    @Test
    public void containsOnlyFilesInsideTheFolder() throws IOException {
        Path folder = temp.newFolder("game").toPath();
        Project project = Project.create(folder);

        assertTrue(project.contains(folder.resolve("src/deep/x.asm")));
        assertFalse(project.contains(folder));
        assertFalse(project.contains(folder.resolveSibling("game2/x.asm")));
        assertFalse(project.contains(folder.resolve("../x.asm")));
    }
}
