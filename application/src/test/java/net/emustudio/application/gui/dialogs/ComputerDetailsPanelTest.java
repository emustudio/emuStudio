/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.settings.ComputerConfig;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static net.emustudio.application.gui.dialogs.PluginLibraryPanelTest.find;
import static org.junit.Assert.*;

public class ComputerDetailsPanelTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private final List<URI> opened = new ArrayList<>();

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

    @Test
    public void testDescriptionAndDocumentationAreShown() throws Exception {
        String url = "https://www.emustudio.net/documentation/user/ssem/";
        ComputerDetailsPanel panel = show("description = \"First one\"\ndocumentationUrl = \"" + url + "\"\n", "");

        SwingUtilities.invokeAndWait(() -> {
            assertEquals("Test", find(panel, JLabel.class).getText());
            assertEquals("First one", find(panel, JTextArea.class).getText());
            find(panel, JButton.class).doClick();
            assertEquals(List.of(URI.create(url)), opened);
        });
    }

    @Test
    public void testMissingDescriptionAndInvalidDocumentationAreNotShown() throws Exception {
        ComputerDetailsPanel panel = show("documentationUrl = \"file:///etc/passwd\"\n", "");

        SwingUtilities.invokeAndWait(() -> {
            assertEquals("Test", find(panel, JLabel.class).getText());
            assertNull(find(panel, JTextArea.class));
            assertNull(find(panel, JButton.class));
        });
    }

    private ComputerDetailsPanel show(String settings) throws Exception {
        return show("", settings);
    }

    private ComputerDetailsPanel show(String about, String settings) throws Exception {
        Path file = folder.newFile("computer.toml").toPath();
        Files.writeString(file, "name = \"Test\"\n" + about + "[CPU]\nid = \"cpu\"\ntype = \"CPU\"\nname = \"cpu\"\npath = \"cpu.jar\"\n"
                + settings);
        ComputerDetailsPanel[] panel = new ComputerDetailsPanel[1];
        try (ComputerConfig computer = ComputerConfig.load(file)) {
            String before = computer.getConfig().toString();
            SwingUtilities.invokeAndWait(() -> {
                panel[0] = new ComputerDetailsPanel(opened::add);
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
