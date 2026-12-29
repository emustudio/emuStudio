/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.*;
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
    private Schema.DescriptorReader descriptors = (type, file) -> descriptor("");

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

    @Test
    public void testPluginDescriptionAndDocumentationAreShown() throws Exception {
        String url = "https://www.emustudio.net/documentation/user/altair8800/8080-cpu";
        descriptors = (type, file) -> descriptor("description: Runs code\ndocumentationUrl: " + url + "\n");
        ComputerDetailsPanel panel = show("");

        SwingUtilities.invokeAndWait(() -> {
            assertEquals(List.of("Test", "CPU \u00b7 Fast CPU"), labels(panel));
            assertEquals("Runs code", find(panel, JTextArea.class).getText());
            find(panel, JButton.class).doClick();
            assertEquals(List.of(URI.create(url)), opened);
        });
    }

    @Test
    public void testProblemOfUnreadablePluginIsShownWithItsSettings() throws Exception {
        descriptors = (type, file) -> {
            throw new IllegalArgumentException("no such file " + file);
        };
        ComputerDetailsPanel panel = show("[CPU.settings]\nzero = 0\n");

        SwingUtilities.invokeAndWait(() -> {
            assertEquals(List.of("Test", "CPU \u00b7 cpu"), labels(panel));
            assertEquals("\u26a0 Cannot read the plugin: no such file cpu.jar", find(panel, JTextArea.class).getText());
            assertNull(find(panel, JButton.class));
            assertEquals(List.of("name=cpu", "path=cpu.jar", "zero=0"), rows(find(panel, JTable.class)));
        });
    }

    private static PluginDescriptor descriptor(String about) {
        return PluginDescriptor.parse(
                "type: cpu\npluginClass: test.Plugin\ntitle: Fast CPU\nversion: 1.0.0\n" + about, "cpu"
        );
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
            Schema schema = new Schema(computer, new AppSettings(Config.inMemory(), RunMode.GUI), descriptors);
            String before = computer.getConfig().toString();
            SwingUtilities.invokeAndWait(() -> {
                panel[0] = new ComputerDetailsPanel(opened::add);
                panel[0].showComputer(schema);
            });
            assertEquals(before, computer.getConfig().toString());
        }
        return panel[0];
    }

    private static List<String> labels(Container container) {
        List<String> labels = new ArrayList<>();
        for (Component component : container.getComponents()) {
            if (component instanceof JLabel) {
                labels.add(((JLabel) component).getText());
            } else if (component instanceof Container) {
                labels.addAll(labels((Container) component));
            }
        }
        return labels;
    }

    private static List<String> rows(JTable table) {
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < table.getRowCount(); i++) {
            rows.add(table.getValueAt(i, 0) + "=" + table.getValueAt(i, 1));
        }
        return rows;
    }
}
