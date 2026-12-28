/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.settings.ComputerConfig;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static net.emustudio.application.gui.dialogs.PluginLibraryPanelTest.find;
import static org.junit.Assert.*;

public class ComputerDetailsPanelTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testStoredSettingsAreShownSortedAndFlat() throws Exception {
        ComputerDetailsPanel panel = show("[CPU.settings]\nzero = 0\nports = [1, 2]\n[CPU.settings.clock]\nkhz = 2000\n");

        SwingUtilities.invokeAndWait(() -> {
            assertEquals(
                    List.of("name=cpu", "path=cpu.jar", "clock.khz=2000", "ports=[1, 2]", "zero=0"),
                    rows(find(panel, JTable.class))
            );
            panel.showComputer(null);
            assertNull(find(panel, JTable.class));
        });
    }

    @Test
    public void testPluginWithoutSettingsIsShownAndNotChanged() throws Exception {
        ComputerDetailsPanel panel = show("");

        SwingUtilities.invokeAndWait(() ->
                assertEquals(List.of("name=cpu", "path=cpu.jar"), rows(find(panel, JTable.class))));
    }

    private ComputerDetailsPanel show(String settings) throws Exception {
        Path file = folder.newFile("computer.toml").toPath();
        Files.writeString(file, "name = \"Test\"\n[CPU]\nid = \"cpu\"\ntype = \"CPU\"\nname = \"cpu\"\npath = \"cpu.jar\"\n"
                + settings);
        ComputerDetailsPanel[] panel = new ComputerDetailsPanel[1];
        try (ComputerConfig computer = ComputerConfig.load(file)) {
            String before = computer.getConfig().toString();
            SwingUtilities.invokeAndWait(() -> {
                panel[0] = new ComputerDetailsPanel();
                panel[0].showComputer(computer);
            });
            assertEquals(before, computer.getConfig().toString());
        }
        return panel[0];
    }

    private static List<String> rows(JTable table) {
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < table.getRowCount(); i++) {
            rows.add(table.getValueAt(i, 0) + "=" + table.getValueAt(i, 1));
        }
        return rows;
    }
}
