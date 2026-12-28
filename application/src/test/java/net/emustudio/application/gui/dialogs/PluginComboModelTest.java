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
import java.util.Collections;
import java.util.List;

import static net.emustudio.application.virtualcomputer.TestPlugins.*;
import static org.junit.Assert.*;

public class PluginComboModelTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testEmptyModel() {
        PluginComboModel comboModel = new PluginComboModel(Collections.emptyList(), false);

        assertNull(comboModel.getSelectedItem());
        assertTrue(comboModel.getSelectedEntry().isEmpty());
        assertEquals(0, comboModel.getSize());
    }

    @Test
    public void testBrokenPluginCannotBeSelected() throws Exception {
        Path directory = folder.getRoot().toPath();
        Files.copy(jar(DEVICE), directory.resolve("terminal.jar"));
        writeJar(directory.resolve("broken.jar"), null, null);
        List<PluginCatalog.Entry> entries = PluginCatalog.list(directory, PluginDescriptor.Type.DEVICE);
        PluginComboModel comboModel = new PluginComboModel(entries, true);
        PluginCatalog.Entry terminal = comboModel.getElementAt(0);
        PluginCatalog.Entry broken = comboModel.getElementAt(1);

        assertNull(comboModel.getSelectedItem());

        comboModel.setSelectedItem(broken);
        assertTrue(comboModel.getSelectedEntry().isEmpty());

        comboModel.setSelectedItem(terminal);
        assertEquals("terminal.jar", comboModel.getSelectedEntry().orElseThrow().getFileName());
    }
}
