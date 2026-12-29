/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.virtualcomputer.PluginCatalog;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/**
 * Installed plugins which can be placed in a schema. A plugin is chosen by a click, or dragged to the schema.
 */
final class PluginLibraryPanel extends JPanel {
    private static final Logger LOGGER = LoggerFactory.getLogger(PluginLibraryPanel.class);
    private static final int CAPTION_LENGTH = 84;

    static final DataFlavor PLUGIN = new DataFlavor(
            DataFlavor.javaJVMLocalObjectMimeType + ";class=" + Item.class.getName(), "Plugin"
    );

    private final JTextField search = new JTextField();
    private final JLabel message = new JLabel("Loading plugins\u2026", SwingConstants.CENTER);
    private final JTree tree = new PluginTree();
    private final JScrollPane scroll = new JScrollPane(tree);
    private List<Item> plugins = List.of();

    /**
     * @param onSelect called when the user selects a plugin; with null if no plugin is selected
     */
    PluginLibraryPanel(Consumer<Item> onSelect) {
        super(new BorderLayout(0, 7));
        setBorder(BorderFactory.createEmptyBorder(0, 10, 8, 8));
        setPreferredSize(new Dimension(292, 0));

        search.putClientProperty("JTextField.placeholderText", "Search plugins");
        search.getAccessibleContext().setAccessibleName("Search plugins");
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                showPlugins();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                showPlugins();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        tree.addTreeSelectionListener(e -> onSelect.accept(getSelected().orElse(null)));
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setVisible(false);

        JPanel body = new JPanel(new BorderLayout());
        body.add(message, BorderLayout.NORTH);
        body.add(scroll, BorderLayout.CENTER);
        add(search, BorderLayout.NORTH);
        add(body, BorderLayout.CENTER);
    }

    /**
     * Reads the installed plugins in the background and shows them.
     */
    void load() {
        new SwingWorker<List<Item>, Void>() {
            @Override
            protected List<Item> doInBackground() throws IOException {
                List<Item> items = new ArrayList<>();
                for (PluginDescriptor.Type type : PluginDescriptor.Type.values()) {
                    PluginCatalog.list(ConfigFiles.getPluginDirectory(type), type)
                            .forEach(entry -> items.add(new Item(type, entry)));
                }
                return items;
            }

            @Override
            protected void done() {
                try {
                    setPlugins(get());
                } catch (ExecutionException e) {
                    LOGGER.error("Could not list plugins", e.getCause());
                    search.setEnabled(false);
                    message.setText("Could not load plugins.");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    void setPlugins(List<Item> plugins) {
        this.plugins = List.copyOf(plugins);
        showPlugins();
    }

    void clearSelection() {
        tree.clearSelection();
    }

    private Optional<Item> getSelected() {
        return itemAt(tree.getSelectionPath()).filter(item -> !item.entry.isBroken());
    }

    private void showPlugins() {
        String[] words = search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
        Map<PluginDescriptor.Type, DefaultMutableTreeNode> types = new EnumMap<>(PluginDescriptor.Type.class);
        Map<PluginDescriptor.Category, DefaultMutableTreeNode> categories = new EnumMap<>(PluginDescriptor.Category.class);
        List<DefaultMutableTreeNode> withoutCategory = new ArrayList<>();
        for (Item item : plugins) {
            if (!item.matches(words)) {
                continue;
            }
            DefaultMutableTreeNode node = new DefaultMutableTreeNode(item);
            DefaultMutableTreeNode type = types.computeIfAbsent(item.type, key -> new DefaultMutableTreeNode(
                    key == PluginDescriptor.Type.DEVICE ? "Devices" : DialogParts.nameOf(key)
            ));
            if (item.type != PluginDescriptor.Type.DEVICE) {
                type.add(node);
            } else {
                item.getCategory().ifPresentOrElse(
                        category -> categories.computeIfAbsent(
                                category, key -> new DefaultMutableTreeNode(DialogParts.nameOf(key))
                        ).add(node),
                        () -> withoutCategory.add(node)
                );
            }
        }
        DefaultMutableTreeNode devices = types.get(PluginDescriptor.Type.DEVICE);
        if (devices != null) {
            categories.values().forEach(devices::add);
            withoutCategory.forEach(devices::add);
        }
        DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        types.values().forEach(root::add);
        tree.setModel(new DefaultTreeModel(root));

        if (!words[0].isEmpty()) {
            for (int row = 0; row < tree.getRowCount(); row++) {
                tree.expandRow(row);
            }
        } else if (devices != null) {
            tree.expandPath(new TreePath(devices.getPath()));
        }
        scroll.setVisible(!types.isEmpty());
        message.setVisible(types.isEmpty());
        message.setText(plugins.isEmpty() ? "No plugins are installed." : "No plugins match the search.");
    }

    private static Optional<Item> itemAt(TreePath path) {
        return Optional.ofNullable(path)
                .map(p -> ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject())
                .filter(Item.class::isInstance)
                .map(Item.class::cast);
    }

    private static String html(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /**
     * An installed plugin.
     */
    static final class Item {
        final PluginDescriptor.Type type;
        final PluginCatalog.Entry entry;

        Item(PluginDescriptor.Type type, PluginCatalog.Entry entry) {
            this.type = Objects.requireNonNull(type);
            this.entry = Objects.requireNonNull(entry);
        }

        private Optional<PluginDescriptor.Category> getCategory() {
            return entry.getDescriptor().flatMap(PluginDescriptor::getCategory);
        }

        /**
         * @return what the plugin is, or why it cannot be used
         */
        private String getDescription() {
            return entry.getError().orElseGet(
                    () -> entry.getDescriptor().flatMap(PluginDescriptor::getDescription).orElse("")
            );
        }

        private boolean matches(String[] words) {
            String searched = String.join(
                    " ", entry.getFileName(), entry.getTitle(), getDescription(), DialogParts.nameOf(type),
                    getCategory().map(DialogParts::nameOf).orElse("")
            ).toLowerCase(Locale.ROOT);
            return List.of(words).stream().allMatch(searched::contains);
        }
    }

    private static final class PluginTree extends JTree {

        private PluginTree() {
            super(new DefaultMutableTreeNode());
            setRootVisible(false);
            setShowsRootHandles(true);
            setRowHeight(0);
            setCellRenderer(new PluginRenderer());
            ToolTipManager.sharedInstance().registerComponent(this);
            if (!GraphicsEnvironment.isHeadless()) {
                setDragEnabled(true);
            }
            setTransferHandler(new TransferHandler() {
                @Override
                public int getSourceActions(JComponent component) {
                    return COPY;
                }

                @Override
                protected Transferable createTransferable(JComponent component) {
                    return itemAt(getSelectionPath())
                            .filter(item -> !item.entry.isBroken())
                            .map(PluginTransfer::new)
                            .orElse(null);
                }
            });
        }

        @Override
        public String getToolTipText(MouseEvent event) {
            return itemAt(getPathForLocation(event.getX(), event.getY()))
                    .map(Item::getDescription)
                    .filter(description -> !description.isEmpty())
                    .map(description -> "<html><div style='width:310px'>" + html(description) + "</div></html>")
                    .orElse(null);
        }
    }

    private static final class PluginTransfer implements Transferable {
        private final Item item;

        private PluginTransfer(Item item) {
            this.item = item;
        }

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
            return item;
        }
    }

    private static final class PluginRenderer extends DefaultTreeCellRenderer {

        private PluginRenderer() {
            setLeafIcon(null);
            setOpenIcon(null);
            setClosedIcon(null);
        }

        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded,
                                                      boolean leaf, int row, boolean hasFocus) {
            super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, hasFocus);
            Object content = ((DefaultMutableTreeNode) value).getUserObject();
            setEnabled(true);
            if (content instanceof Item) {
                Item item = (Item) content;
                String caption = item.getDescription();
                if (caption.length() > CAPTION_LENGTH) {
                    caption = caption.substring(0, CAPTION_LENGTH - 3).stripTrailing() + "\u2026";
                }
                setText("<html><div style='width:145px'><b>" + html(item.entry.getTitle()) + "</b><br>" + html(caption)
                        + "</div></html>");
                setEnabled(!item.entry.isBroken());
            }
            setBorder(BorderFactory.createEmptyBorder(2, 1, 2, 1));
            return this;
        }
    }
}
