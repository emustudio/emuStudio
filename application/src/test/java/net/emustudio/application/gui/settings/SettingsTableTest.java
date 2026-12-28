/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.PluginSettingsImpl;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.Optional;

import static net.emustudio.application.settings.PluginSettingsImplTest.DESCRIPTOR;
import static org.junit.Assert.*;

public class SettingsTableTest {
    private static final int TEXT = 0;
    private static final int COUNT = 1;
    private static final int BAUD = 4;
    private static final int DISKS = 11;

    private final PluginSettingsImpl settings = new PluginSettingsImpl(DESCRIPTOR, Config.inMemory());

    @Test
    public void testDefaultIsShownButNotStored() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTable table = createTable().getTable();

            assertEquals("hello", table.getValueAt(TEXT, 1));
            assertTrue(table.editCellAt(TEXT, 1));
            assertTrue(table.getCellEditor().stopCellEditing());
            assertEquals(Optional.empty(), settings.get("text", String.class));
        });
    }

    @Test
    public void testInvalidValueIsExplainedAndNotStored() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SettingsTable panel = createTable();
            JTable table = panel.getTable();

            assertTrue(table.editCellAt(COUNT, 1));
            ((JTextField) table.getEditorComponent()).setText("many");
            assertFalse(panel.stopEditing());
            assertTrue(panel.getError().isPresent());
            assertEquals(Optional.empty(), settings.get("count", Long.class));

            ((JTextField) table.getEditorComponent()).setText("42");
            assertTrue(panel.stopEditing());
            assertTrue(panel.getError().isEmpty());
            assertEquals(Optional.of(42L), settings.get("count", Long.class));
        });
    }

    @Test
    public void testChoiceIsSelected() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTable table = createTable().getTable();

            assertTrue(table.editCellAt(BAUD, 1));
            ((JComboBox<?>) table.getEditorComponent()).setSelectedItem(300L);

            assertFalse(table.isEditing());
            assertEquals(Optional.of(300L), settings.get("baud", Long.class));
        });
    }

    @Test
    public void testListIsNotEditedInTheTable() throws Exception {
        SwingUtilities.invokeAndWait(() -> assertFalse(createTable().getTable().editCellAt(DISKS, 1)));
    }

    @Test
    public void testRemovedValueReturnsToTheDefault() throws Exception {
        settings.set("text", "hi");
        SwingUtilities.invokeAndWait(() -> {
            SettingsTable panel = createTable();
            JButton remove = findRemove(panel);
            assertFalse(remove.isEnabled());

            panel.getTable().setRowSelectionInterval(TEXT, TEXT);
            assertTrue(remove.isEnabled());
            remove.doClick();

            assertEquals(Optional.empty(), settings.get("text", String.class));
            assertEquals("hello", panel.getTable().getValueAt(TEXT, 1));
            assertFalse(remove.isEnabled());
        });
    }

    private SettingsTable createTable() {
        SettingsTable table = new SettingsTable(() -> {
        });
        table.showSettings(DESCRIPTOR, settings);
        return table;
    }

    private static JButton findRemove(Container root) {
        for (Component child : List.of(root.getComponents())) {
            if (child instanceof JButton && "Remove".equals(((JButton) child).getText())) {
                return (JButton) child;
            }
            JButton found = child instanceof Container ? findRemove((Container) child) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
