/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.ui.NoGuiDialogsImpl;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.swing.SwingDisplay;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.Test;

import javax.swing.*;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.*;

public class SettingsDialogTest extends AbstractSwingTest {
    private static final PluginDescriptor TERMINAL = descriptor(
            "device\ncategory: other", "{name: columns, label: Columns, type: integer}"
    );
    private static final PluginDescriptor PRINTER = descriptor(
            "device\ncategory: other", "{name: paper, label: Paper columns, type: integer}"
    );
    private static final PluginDescriptor MEMORY = descriptor(
            "memory",
            "{name: size, label: Memory size, type: integer, default: 16}",
            "{name: banks, label: Banks, description: At most 256, type: integer}"
    );

    private final PluginSettingsImpl memorySettings = new PluginSettingsImpl(MEMORY, Config.inMemory());

    @Test
    public void testPluginsAreGroupedByType() {
        JDialog dialog = show();

        assertEquals(List.of("Memory", "ram", "Devices", "terminal", "printer"), rows(dialog));
        assertEquals("ram", selected(dialog));
    }

    @Test
    public void testTypingFiltersPluginsAndTheirSettings() throws Exception {
        JDialog dialog = show();

        setText(search(dialog), "COLUMNS pap");

        assertEquals(List.of("Devices", "printer"), rows(dialog));
        assertEquals("printer", selected(dialog));
        await("only the found setting", () -> isShown(dialog, "Paper columns:") && !isShown(dialog, "Memory size:"));

        setText(search(dialog), "ram bank");

        await("one setting of the page", () -> isShown(dialog, "Banks:") && !isShown(dialog, "Memory size:"));
    }

    @Test
    public void testDescriptionIsFoundAndHiddenWithItsSetting() throws Exception {
        JDialog dialog = show();
        await("description", () -> isShown(dialog, "At most 256"));

        setText(search(dialog), "memory size");
        await("only the memory size", () -> isShown(dialog, "Memory size:") && !isShown(dialog, "At most 256"));

        setText(search(dialog), "at most");
        await("setting with the description", () -> isShown(dialog, "Banks:") && isShown(dialog, "At most 256"));
        assertFalse(isShown(dialog, "Memory size:"));
    }

    @Test
    public void testNothingFoundShowsMessageUntilEscapeClearsSearch() throws Exception {
        JDialog dialog = show();
        JTextField search = search(dialog);

        setText(search, "nonsense");

        assertEquals(List.of(), rows(dialog));
        await("message", () -> isShown(dialog, "No settings match the search."));

        runOnEdt(() -> search.dispatchEvent(
                new KeyEvent(search, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED)
        ));

        assertEquals("", onEdt(search::getText));
        assertTrue(onEdt(dialog::isShowing));
        assertEquals("ram", selected(dialog));
        await("page", () -> isShown(dialog, "Memory size:") && !isShown(dialog, "No settings match the search."));
    }

    @Test
    public void testHiddenSettingsAreSaved() {
        JDialog dialog = show();
        setText(findComponent(dialog, JTextField.class, field -> "16".equals(field.getText())), "32");

        setText(search(dialog), "paper");
        triggerButton(findButton(dialog, "Save"));

        assertFalse(onEdt(dialog::isShowing));
        assertEquals(Optional.of(32L), memorySettings.get("size", Long.class));
    }

    private JDialog show() {
        List<SettingsDialog.Plugin> plugins = List.of(
                new SettingsDialog.Plugin("terminal", TERMINAL, new PluginSettingsImpl(TERMINAL, Config.inMemory()), Optional.empty()),
                new SettingsDialog.Plugin("ram", MEMORY, memorySettings, Optional.empty()),
                new SettingsDialog.Plugin("printer", PRINTER, new PluginSettingsImpl(PRINTER, Config.inMemory()), Optional.empty())
        );
        SwingUtilities.invokeLater(() -> new SettingsDialog(
                new PluginWindows(new SwingDisplay()), plugins, () -> {}, new NoGuiDialogsImpl()
        ).show());
        return waitForWindow(JDialog.class, dialog -> "Settings".equals(dialog.getTitle()));
    }

    private JTextField search(JDialog dialog) {
        return findComponent(dialog, JTextField.class,
                field -> "Search settings".equals(field.getAccessibleContext().getAccessibleName()));
    }

    private JTree tree(JDialog dialog) {
        return findComponent(dialog, JTree.class, tree -> true);
    }

    private List<String> rows(JDialog dialog) {
        JTree tree = tree(dialog);
        return onEdt(() -> IntStream.range(0, tree.getRowCount())
                .mapToObj(row -> tree.getPathForRow(row).getLastPathComponent().toString())
                .collect(Collectors.toList()));
    }

    private String selected(JDialog dialog) {
        JTree tree = tree(dialog);
        return onEdt(() -> String.valueOf(tree.getLastSelectedPathComponent()));
    }

    private boolean isShown(JDialog dialog, String label) {
        try {
            findComponent(dialog, JLabel.class, l -> label.equals(l.getText()) && l.isShowing());
            return true;
        } catch (AssertionError e) {
            return false;
        }
    }

    /**
     * Widgets are drawn in the next frame, not immediately.
     */
    private static void await(String what, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (!condition.getAsBoolean()) {
            assertTrue("Timeout: " + what, System.currentTimeMillis() < deadline);
            Thread.sleep(20);
        }
    }

    private static PluginDescriptor descriptor(String type, String... settings) {
        return PluginDescriptor.parse(
                "type: " + type + "\npluginClass: test.Plugin\ntitle: Test\nversion: 1.0.0\nsettings:\n  - "
                        + String.join("\n  - ", settings) + "\n",
                "test"
        );
    }
}
