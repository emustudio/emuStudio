/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.virtualcomputer.ContextResolver;
import net.emustudio.application.virtualcomputer.PluginCatalog;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

final class PluginLibraryPanel extends JPanel {
    static final DataFlavor PLUGIN = new DataFlavor(DataFlavor.javaJVMLocalObjectMimeType
            + ";class=" + PluginCatalog.Entry.class.getName(), "Plugin");

    private final JTextField search = new JTextField();
    private final JLabel scope = new JLabel();
    private final JButton clearScope = new JButton("Clear");
    private final JLabel empty = new JLabel("Loading plugins…");
    private final JTree tree = new JTree(new DefaultMutableTreeNode()) {
        @Override
        public String getToolTipText(java.awt.event.MouseEvent event) {
            Item item = itemAt(getPathForLocation(event.getX(), event.getY()));
            if (item == null) {
                return null;
            }
            String description = item.entry.descriptor().orElseThrow().description();
            return "<html><div style='width:310px'>" + html(description)
                    + (item.check == null ? "" : "<br><b>" + html(item.check.status.label()) + "</b> "
                    + html(item.check.reason)) + "</div></html>";
        }
    };
    private final JScrollPane scroll = new JScrollPane(tree);
    private final Consumer<PluginCatalog.Entry> selected;
    private final Consumer<String> explain;
    private List<PluginCatalog.Entry> entries = List.of();
    private PLUGIN_TYPE replacementType;
    private Function<PluginCatalog.Entry, ContextResolver.Result> check;

    PluginLibraryPanel(Consumer<PluginCatalog.Entry> selected, Consumer<String> explain, Runnable onClear) {
        super(new BorderLayout(0, 7));
        this.selected = selected;
        this.explain = explain;
        setBorder(BorderFactory.createEmptyBorder(10, 10, 8, 8));
        setPreferredSize(new Dimension(292, 0));
        setMinimumSize(new Dimension(212, 0));
        search.setName("schemaPluginSearch");
        search.putClientProperty("JTextField.placeholderText", "Search plugins");
        search.getAccessibleContext().setAccessibleName("Search plugins by name, purpose, category or tag");
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                rebuild();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                rebuild();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                rebuild();
            }
        });

        JPanel header = new JPanel(new BorderLayout(0, 7));
        header.add(heading("Plugins"), BorderLayout.NORTH);
        header.add(search, BorderLayout.CENTER);
        JPanel scopePanel = new JPanel(new BorderLayout(4, 0));
        scopePanel.add(scope, BorderLayout.CENTER);
        scopePanel.add(clearScope, BorderLayout.LINE_END);
        header.add(scopePanel, BorderLayout.SOUTH);
        clearScope.addActionListener(event -> onClear.run());
        scope.setVisible(false);
        clearScope.setVisible(false);

        tree.setName("schemaPluginLibrary");
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setRowHeight(0);
        tree.setToolTipText("");
        tree.setCellRenderer(new LibraryRenderer());
        if (!GraphicsEnvironment.isHeadless()) {
            tree.setDragEnabled(true);
        }
        tree.setTransferHandler(new TransferHandler() {
            @Override
            public int getSourceActions(JComponent component) {
                return COPY;
            }

            @Override
            protected Transferable createTransferable(JComponent component) {
                Item item = itemAt(tree.getSelectionPath());
                return item != null && item.selectable() ? transferable(item.entry) : null;
            }
        });
        tree.addTreeSelectionListener(event -> {
            Item item = itemAt(tree.getSelectionPath());
            selected.accept(item != null && item.selectable() ? item.entry : null);
            if (item != null && item.check != null) {
                explain.accept(item.check.status.label() + " · " + item.check.reason);
            }
        });
        empty.setHorizontalAlignment(SwingConstants.CENTER);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setVisible(false);
        add(header, BorderLayout.NORTH);
        JPanel body = new JPanel(new BorderLayout());
        body.add(scroll, BorderLayout.CENTER);
        body.add(empty, BorderLayout.NORTH);
        add(body, BorderLayout.CENTER);
    }

    void setPlugins(List<PluginCatalog.Entry> plugins) {
        entries = plugins;
        rebuild();
    }

    void showScope(String text, PLUGIN_TYPE type, Function<PluginCatalog.Entry, ContextResolver.Result> check) {
        replacementType = type;
        this.check = check;
        scope.setText(text);
        scope.setToolTipText(text);
        scope.setVisible(!text.isEmpty());
        clearScope.setVisible(!text.isEmpty());
        search.setText("");
        rebuild();
        search.requestFocusInWindow();
    }

    void clearSelection() {
        tree.clearSelection();
    }

    boolean canPlace(PluginCatalog.Entry entry) {
        return entries.contains(entry) && (replacementType == null || replacementType == entry.type())
                && (check == null || check.apply(entry).status != ContextResolver.Status.MISMATCH);
    }

    void refreshScope() {
        if (check != null) {
            rebuild();
        }
    }

    private void rebuild() {
        String query = search.getText().strip().toLowerCase(Locale.ROOT);
        List<Item> filtered = new ArrayList<>();
        for (PluginCatalog.Entry entry : entries) {
            if ((replacementType == null || replacementType == entry.type()) && matches(entry, query)) {
                filtered.add(new Item(entry, check == null ? null : check.apply(entry)));
            }
        }
        if (check != null) {
            filtered.sort(Comparator.comparingInt(Item::rank));
        }

        var root = new DefaultMutableTreeNode();
        Map<PLUGIN_TYPE, DefaultMutableTreeNode> groups = new EnumMap<>(PLUGIN_TYPE.class);
        Map<PluginDescriptor.Category, DefaultMutableTreeNode> categories = new EnumMap<>(PluginDescriptor.Category.class);
        for (Item item : filtered) {
            PLUGIN_TYPE type = item.entry.type();
            var group = groups.computeIfAbsent(type, key -> new DefaultMutableTreeNode(
                    key == PLUGIN_TYPE.DEVICE ? "Devices" : PluginCatalog.typeLabel(key)));
            if (type == PLUGIN_TYPE.DEVICE) {
                var category = item.entry.descriptor().orElseThrow().category();
                categories.computeIfAbsent(category, key -> new DefaultMutableTreeNode(key.label()))
                        .add(new DefaultMutableTreeNode(item));
            } else {
                group.add(new DefaultMutableTreeNode(item));
            }
        }
        if (groups.containsKey(PLUGIN_TYPE.DEVICE)) {
            categories.values().forEach(groups.get(PLUGIN_TYPE.DEVICE)::add);
        }
        groups.values().forEach(root::add);
        tree.setModel(new DefaultTreeModel(root));
        if (!query.isEmpty() || check != null || replacementType != null) {
            for (int row = 0; row < tree.getRowCount(); row++) {
                tree.expandRow(row);
            }
        } else if (groups.containsKey(PLUGIN_TYPE.DEVICE)) {
            tree.expandPath(new TreePath(groups.get(PLUGIN_TYPE.DEVICE).getPath()));
        }
        scroll.setVisible(!filtered.isEmpty());
        empty.setVisible(filtered.isEmpty());
        empty.setText(entries.isEmpty() ? "No selectable plugins installed." : "No plugins match the search.");
    }

    private static boolean matches(PluginCatalog.Entry entry, String term) {
        PluginDescriptor descriptor = entry.descriptor().orElseThrow();
        String searchable = String.join(" ", entry.filename(), descriptor.title(), descriptor.description(),
                PluginCatalog.typeLabel(entry.type()), descriptor.category().label(), String.join(" ", descriptor.tags()))
                .toLowerCase(Locale.ROOT);
        for (String word : term.split("\\s+")) {
            if (!searchable.contains(word)) {
                return false;
            }
        }
        return true;
    }

    private static Item itemAt(TreePath path) {
        if (path == null) {
            return null;
        }
        Object value = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
        return value instanceof Item ? (Item) value : null;
    }

    private static Transferable transferable(PluginCatalog.Entry entry) {
        return new Transferable() {
            @Override
            public DataFlavor[] getTransferDataFlavors() {
                return new DataFlavor[]{PLUGIN};
            }

            @Override
            public boolean isDataFlavorSupported(DataFlavor flavor) {
                return PLUGIN.equals(flavor);
            }

            @Override
            public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
                if (!isDataFlavorSupported(flavor)) {
                    throw new UnsupportedFlavorException(flavor);
                }
                return entry;
            }
        };
    }

    static JLabel heading(String text) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, label.getFont().getSize2D() + 2));
        return label;
    }

    private static String html(String content) {
        return content.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static final class Item {
        final PluginCatalog.Entry entry;
        final ContextResolver.Result check;

        Item(PluginCatalog.Entry entry, ContextResolver.Result check) {
            this.entry = entry;
            this.check = check;
        }

        boolean selectable() {
            return check == null || check.status != ContextResolver.Status.MISMATCH;
        }

        int rank() {
            if (check == null || check.status == ContextResolver.Status.MATCH) {
                return 0;
            }
            return selectable() ? 1 : 2;
        }
    }

    private static final class LibraryRenderer extends DefaultTreeCellRenderer {
        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded,
                                                       boolean leaf, int row, boolean focus) {
            super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, focus);
            Object item = ((DefaultMutableTreeNode) value).getUserObject();
            if (item instanceof Item) {
                Item plugin = (Item) item;
                var descriptor = plugin.entry.descriptor().orElseThrow();
                String caption = descriptor.description();
                if (caption.length() > 84) {
                    caption = caption.substring(0, 81).stripTrailing() + "…";
                }
                setText("<html><div style='width:145px'><b>" + html(descriptor.title())
                        + "</b><br>" + html(caption)
                        + (plugin.check == null ? "" : "<br><b>" + html(plugin.check.status.label()) + "</b>")
                        + "</div></html>");
                setIcon(null);
                setEnabled(plugin.selectable());
            } else {
                setEnabled(true);
            }
            setBorder(BorderFactory.createEmptyBorder(2, 1, 2, 1));
            return this;
        }
    }
}
