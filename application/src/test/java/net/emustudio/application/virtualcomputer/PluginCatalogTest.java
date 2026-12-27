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
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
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
