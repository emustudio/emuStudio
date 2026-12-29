/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.virtualcomputer.PluginCatalog;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static net.emustudio.application.virtualcomputer.TestPlugins.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class PluginLibraryPanelTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final List<PluginLibraryPanel.Item> selected = new ArrayList<>();
    private List<PluginLibraryPanel.Item> plugins;

    @Before
    public void setUp() throws Exception {
        Path directory = folder.getRoot().toPath();
        String descriptor = "pluginClass: test.Plugin\nversion: 1.0.0\n";
        writeJar(directory.resolve("fast.jar"), descriptor + "type: cpu\ntitle: Fast CPU\n", null);
        writeJar(directory.resolve("disk.jar"), descriptor + "type: device\ntitle: Drive\ncategory: storage\n", null);
        writeJar(directory.resolve("other.jar"), descriptor + "type: device\ntitle: Other device\ncategory: other\n", null);
        Files.createDirectory(directory.resolve("bad"));
        writeJar(directory.resolve("bad/broken.jar"), null, null);

        plugins = new ArrayList<>();
        addPlugins(directory, PluginDescriptor.Type.CPU);
        addPlugins(directory, PluginDescriptor.Type.DEVICE);
        plugins.removeIf(item -> item.entry.isBroken());
        addPlugins(directory.resolve("bad"), PluginDescriptor.Type.DEVICE);
    }

    @Test
    public void testPluginsAreGroupedByTypeAndCategory() throws Exception {
        SwingUtilities.invokeAndWait(() -> assertEquals(
                "[CPU[fast.jar], Devices[Storage[disk.jar], Other[other.jar], broken.jar]]",
                describe((DefaultMutableTreeNode) tree(createPanel()).getModel().getRoot())
        ));
    }

    @Test
    public void testSearchShowsOnlyPluginsWithAllWords() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginLibraryPanel panel = createPanel();
            JTree tree = tree(panel);

            find(panel, JTextField.class).setText("STORAGE driv");
            assertEquals("[Devices[Storage[disk.jar]]]", describe((DefaultMutableTreeNode) tree.getModel().getRoot()));
            assertEquals("the found plugin is not hidden in a collapsed node", 3, tree.getRowCount());

            find(panel, JTextField.class).setText("storage cpu");
            assertEquals(0, tree.getRowCount());
        });
    }

    @Test
    public void testBrokenPluginCannotBeSelected() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTree tree = tree(createPanel());
            tree.expandRow(3);
            int last = tree.getRowCount() - 1;

            tree.setSelectionRow(last - 1);
            assertEquals("other.jar", selected.get(0).entry.getFileName());
            tree.setSelectionRow(last);
            assertNull(selected.get(1));
        });
    }

    private void addPlugins(Path directory, PluginDescriptor.Type type) throws Exception {
        PluginCatalog.list(directory, type).forEach(entry -> plugins.add(new PluginLibraryPanel.Item(type, entry)));
    }

    private PluginLibraryPanel createPanel() {
        PluginLibraryPanel panel = new PluginLibraryPanel(selected::add);
        panel.setPlugins(plugins);
        return panel;
    }

    private static JTree tree(PluginLibraryPanel panel) {
        return find(panel, JTree.class);
    }

    private static String describe(DefaultMutableTreeNode node) {
        Object content = node.getUserObject();
        String name = content instanceof PluginLibraryPanel.Item
                ? ((PluginLibraryPanel.Item) content).entry.getFileName()
                : (content == null ? "" : content.toString());
        List<String> children = new ArrayList<>();
        for (int i = 0; i < node.getChildCount(); i++) {
            children.add(describe((DefaultMutableTreeNode) node.getChildAt(i)));
        }
        return children.isEmpty() ? name : name + children;
    }

    static <T extends Component> T find(Container root, Class<T> type) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) {
                return type.cast(child);
            }
            T found = child instanceof Container ? find((Container) child, type) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
