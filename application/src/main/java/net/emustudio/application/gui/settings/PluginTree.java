/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.settings;

import net.emustudio.application.Palette;
import net.emustudio.emulib.plugin.PluginDescriptor;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.*;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Plugins grouped by their type. A plugin with invalid settings has the color of errors.
 */
final class PluginTree extends JTree {
    private boolean updating;

    /**
     * @param hasErrors tells whether a plugin has invalid settings
     * @param onSelect  called when the user selects a plugin; with null if a type is selected, or nothing
     */
    PluginTree(Predicate<SettingsDialog.Plugin> hasErrors, Consumer<SettingsDialog.Plugin> onSelect) {
        super(new DefaultMutableTreeNode());
        setRootVisible(false);
        setShowsRootHandles(true);
        getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        getAccessibleContext().setAccessibleName("Plugins");
        setCellRenderer(new PluginRenderer(hasErrors));
        ToolTipManager.sharedInstance().registerComponent(this);
        addTreeSelectionListener(e -> {
            if (!updating) {
                onSelect.accept(pluginOf(getLastSelectedPathComponent()));
            }
        });
    }

    /**
     * Replaces the plugins. The selection listener is not called.
     *
     * @param plugins  shown plugins
     * @param selected one of the plugins, or null
     */
    void setPlugins(List<SettingsDialog.Plugin> plugins, SettingsDialog.Plugin selected) {
        Map<PluginDescriptor.Type, DefaultMutableTreeNode> types = new EnumMap<>(PluginDescriptor.Type.class);
        TreePath selectedPath = null;
        DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        for (SettingsDialog.Plugin plugin : plugins) {
            DefaultMutableTreeNode type = types.computeIfAbsent(plugin.getType(), key -> {
                DefaultMutableTreeNode node = new DefaultMutableTreeNode(nameOf(key));
                root.add(node);
                return node;
            });
            DefaultMutableTreeNode node = new DefaultMutableTreeNode(plugin);
            type.add(node);
            if (plugin == selected) {
                selectedPath = new TreePath(node.getPath());
            }
        }
        updating = true;
        try {
            setModel(new DefaultTreeModel(root));
            for (int row = 0; row < getRowCount(); row++) {
                expandRow(row);
            }
            setSelectionPath(selectedPath);
            if (selectedPath != null) {
                scrollPathToVisible(selectedPath);
            }
        } finally {
            updating = false;
        }
    }

    static String nameOf(PluginDescriptor.Type type) {
        switch (type) {
            case COMPILER:
                return "Compiler";
            case CPU:
                return "CPU";
            case MEMORY:
                return "Memory";
            default:
                return "Devices";
        }
    }

    private static SettingsDialog.Plugin pluginOf(Object node) {
        Object content = (node == null) ? null : ((DefaultMutableTreeNode) node).getUserObject();
        return (content instanceof SettingsDialog.Plugin) ? (SettingsDialog.Plugin) content : null;
    }

    private static final class PluginRenderer extends DefaultTreeCellRenderer {
        private final Predicate<SettingsDialog.Plugin> hasErrors;

        private PluginRenderer(Predicate<SettingsDialog.Plugin> hasErrors) {
            this.hasErrors = Objects.requireNonNull(hasErrors);
            setLeafIcon(null);
            setOpenIcon(null);
            setClosedIcon(null);
        }

        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded,
                                                      boolean leaf, int row, boolean hasFocus) {
            super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, hasFocus);
            SettingsDialog.Plugin plugin = pluginOf(value);
            boolean invalid = plugin != null && hasErrors.test(plugin);
            if (invalid && !selected) {
                setForeground(Palette.current().error);
            }
            setToolTipText(invalid ? "Some values are invalid" : null);
            return this;
        }
    }
}
