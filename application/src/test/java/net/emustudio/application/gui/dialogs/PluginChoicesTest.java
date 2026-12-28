/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.virtualcomputer.PluginCatalog;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static net.emustudio.application.virtualcomputer.TestPlugins.*;
import static org.junit.Assert.*;

public class PluginChoicesTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testBrokenPluginIsLastAndCannotBeSelected() throws Exception {
        Path directory = folder.getRoot().toPath();
        Files.copy(jar(DEVICE), directory.resolve("terminal.jar"));
        writeJar(directory.resolve("broken.jar"), null, null);

        List<PluginCatalog.Entry> entries = PluginChoices.groupByCategory(
                PluginCatalog.list(directory, PluginDescriptor.Type.DEVICE)
        );

        assertEquals("terminal.jar", entries.get(0).getFileName());
        PluginCatalog.Entry broken = entries.get(1);
        assertTrue(broken.isBroken());
        assertEquals(broken.getError().orElseThrow(), PluginChoices.tooltip(broken));
    }
}
