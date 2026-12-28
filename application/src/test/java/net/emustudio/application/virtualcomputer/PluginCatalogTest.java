/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static net.emustudio.application.virtualcomputer.TestPlugins.*;
import static org.junit.Assert.*;

public class PluginCatalogTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testListsPluginsOfTheTypeThenBrokenOnes() throws Exception {
        Path directory = folder.getRoot().toPath();
        Files.copy(jar(MEMORY), directory.resolve("ram.jar"));
        Files.copy(jar(CPU), directory.resolve("cpu.jar"));
        writeJar(directory.resolve("broken.jar"), null, null);
        Files.writeString(directory.resolve("readme.txt"), "not a plugin");

        List<PluginCatalog.Entry> entries = PluginCatalog.list(directory, PluginDescriptor.Type.MEMORY);

        assertEquals(3, entries.size());
        PluginCatalog.Entry memory = entries.get(0);
        assertFalse(memory.isBroken());
        assertEquals("ram.jar", memory.getFileName());
        assertEquals("Test memory", memory.getTitle());
        assertTrue(memory.getError().isEmpty());

        PluginCatalog.Entry broken = entries.get(1);
        assertTrue(broken.isBroken());
        assertEquals("broken.jar", broken.getTitle());
        assertTrue(broken.getError().orElseThrow().contains("broken.jar"));

        PluginCatalog.Entry cpu = entries.get(2);
        assertTrue(cpu.isBroken());
        assertTrue(cpu.getError().orElseThrow().contains("CPU"));
    }

    @Test
    public void testMissingDirectoryHasNoPlugins() throws Exception {
        assertTrue(PluginCatalog.list(folder.getRoot().toPath().resolve("missing"), PluginDescriptor.Type.CPU).isEmpty());
    }
}
