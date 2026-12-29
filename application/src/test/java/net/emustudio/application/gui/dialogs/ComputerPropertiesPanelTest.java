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
import java.util.Optional;
import java.util.function.Consumer;

import static net.emustudio.application.gui.dialogs.PluginLibraryPanelTest.find;
import static org.junit.Assert.*;

public class ComputerPropertiesPanelTest {
    private static final String URL = "https://www.emustudio.net/";

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testEditedPropertiesAreInTheFileAfterSave() throws Exception {
        // new keys must not end in the table of the CPU
        Path file = file("name = \"Test\"\n[CPU]\nname = \"cpu\"\n");

        edit(file, panel -> {
            description(panel).setText("First \"one\"\nof two lines\n");
            find(panel, JTextField.class).setText(" " + URL + " ");
            assertTrue(panel.checkInput());
            panel.save();
        });

        try (ComputerConfig computer = ComputerConfig.load(file)) {
            assertEquals("First \"one\"\nof two lines", computer.getDescription().orElseThrow());
            assertEquals(URL, computer.getDocumentationAddress().orElseThrow());
        }
    }

    @Test
    public void testBlankPropertiesAreRemovedFromTheFile() throws Exception {
        Path file = file("name = \"Test\"\ndescription = \"Old\"\ndocumentationUrl = \"" + URL + "\"\n");

        edit(file, panel -> {
            assertEquals("Old", description(panel).getText());
            assertEquals(URL, find(panel, JTextField.class).getText());
            description(panel).setText(" ");
            find(panel, JTextField.class).setText("");
            assertTrue(panel.checkInput());
            panel.save();
        });

        try (ComputerConfig computer = ComputerConfig.load(file)) {
            assertEquals(Optional.empty(), computer.getDescription());
            assertEquals(Optional.empty(), computer.getDocumentationAddress());
        }
    }

    @Test
    public void testInvalidAddressIsShownUntilItIsCorrected() throws Exception {
        edit(file("name = \"Test\"\ndocumentationUrl = \"www.emustudio.net\"\n"), panel -> {
            JTextField address = find(panel, JTextField.class);
            assertEquals("www.emustudio.net", address.getText());
            assertFalse(panel.checkInput());
            assertEquals("error", address.getClientProperty("JComponent.outline"));

            address.setText(URL);
            assertNull(address.getClientProperty("JComponent.outline"));
            assertTrue(panel.checkInput());
        });
    }

    private Path file(String content) throws Exception {
        return Files.writeString(folder.newFile("computer.toml").toPath(), content);
    }

    private static void edit(Path file, Consumer<ComputerPropertiesPanel> action) throws Exception {
        try (ComputerConfig computer = ComputerConfig.load(file)) {
            SwingUtilities.invokeAndWait(() -> action.accept(new ComputerPropertiesPanel(computer)));
        }
    }

    private static JTextArea description(ComputerPropertiesPanel panel) {
        return find(find(panel, JScrollPane.class), JTextArea.class);
    }
}
