/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.Element;
import net.emustudio.application.settings.*;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static net.emustudio.application.gui.dialogs.PluginLibraryPanelTest.find;
import static net.emustudio.application.settings.PluginSettingsImplTest.DESCRIPTOR;
import static org.junit.Assert.*;

public class PluginDetailsPanelTest {
    private static final int BOTH = 2;
    private static final int FROM_PORT = 3;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final AtomicInteger changes = new AtomicInteger();
    private ComputerConfig config;
    private Schema schema;
    private final JComponent computer = new JPanel();
    private Element cpu;
    private Element memory;

    @Before
    public void setUp() throws Exception {
        config = ComputerConfig.create("Test", folder.getRoot().toPath().resolve("computer.toml"));
        config.setCPU(plugin("cpu", PluginDescriptor.Type.CPU));
        config.setMemory(plugin("memory", PluginDescriptor.Type.MEMORY));
        config.setConnections(List.of(PluginConnection.create("cpu", "memory", false, List.of())));
        PluginDescriptor plain = PluginDescriptor.parse(
                "type: memory\npluginClass: test.Plugin\ntitle: Plain memory\nversion: 1.0.0\n", "memory"
        );
        schema = new Schema(config, new AppSettings(Config.inMemory(), RunMode.GUI),
                (type, file) -> type == PluginDescriptor.Type.CPU ? DESCRIPTOR : plain);
        cpu = element(PluginDescriptor.Type.CPU);
        memory = element(PluginDescriptor.Type.MEMORY);
    }

    @After
    public void tearDown() {
        config.close();
    }

    @Test
    public void testDetailsFollowTheShownPlugin() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginDetailsPanel panel = createPanel();
            assertEquals("Computer", panel.getTitle().getText());
            assertTrue(SwingUtilities.isDescendingFrom(computer, panel));

            panel.showElement(cpu);
            assertEquals("Test", panel.getTitle().getText());
            assertEquals(DESCRIPTOR.getSettings().size(), find(panel, JTable.class).getRowCount());

            panel.showElement(memory);
            assertEquals("Plain memory", panel.getTitle().getText());
            assertEquals(1, find(panel, ConnectionsTable.class).getRowCount());

            panel.showElement(null);
            assertTrue(panel.getElement().isEmpty());
            assertTrue(SwingUtilities.isDescendingFrom(computer, panel));
            assertNull(find(panel, JTable.class));
        });
    }

    @Test
    public void testConnectionIsChanged() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginDetailsPanel panel = createPanel();
            panel.showElement(memory);
            ConnectionsTable table = find(panel, ConnectionsTable.class);

            table.setValueAt(true, 0, BOTH);
            table.setValueAt("data", 0, FROM_PORT);

            assertTrue(schema.getConnectionLines().get(0).isBidirectional());
            assertEquals("data", schema.getConnectionLines().get(0).getFromPort());
            assertEquals(2, changes.get());
        });
    }

    @Test
    public void testInvalidConnectionIdStaysInTheEditor() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginDetailsPanel panel = createPanel();
            panel.showElement(memory);
            ConnectionsTable table = find(panel, ConnectionsTable.class);

            assertTrue(table.editCellAt(0, FROM_PORT));
            ((JTextField) table.getEditorComponent()).setText("Not valid");
            assertFalse(panel.stopEditing());
            assertEquals("default", schema.getConnectionLines().get(0).getFromPort());

            ((JTextField) table.getEditorComponent()).setText("valid");
            assertTrue(panel.stopEditing());
            assertEquals("valid", schema.getConnectionLines().get(0).getFromPort());
        });
    }

    @Test
    public void testSelectedConnectionIsRemoved() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginDetailsPanel panel = createPanel();
            panel.showElement(memory);
            ConnectionsTable table = find(panel, ConnectionsTable.class);

            JButton remove = removeConnectionButton(panel);
            assertFalse(remove.isEnabled());

            table.setRowSelectionInterval(0, 0);
            assertTrue(remove.isEnabled());
            remove.doClick();

            assertTrue(schema.getConnectionLines().isEmpty());
            assertNull(find(panel, ConnectionsTable.class));
            assertEquals(1, changes.get());
        });
    }

    private static JButton removeConnectionButton(Container container) {
        for (Component component : container.getComponents()) {
            if (component instanceof JButton
                    && "Remove the selected connection".equals(((JButton) component).getToolTipText())) {
                return (JButton) component;
            }
            JButton found = component instanceof Container ? removeConnectionButton((Container) component) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private PluginDetailsPanel createPanel() {
        return new PluginDetailsPanel(schema, computer, element -> {
        }, changes::incrementAndGet);
    }

    private Element element(PluginDescriptor.Type type) {
        return schema.getAllElements().stream()
                .filter(element -> element.getPluginType() == type)
                .findFirst().orElseThrow();
    }

    private static PluginConfig plugin(String id, PluginDescriptor.Type type) {
        return PluginConfig.create(id, type, id, id + ".jar", SchemaPoint.of(100, 100), Config.inMemory());
    }
}
