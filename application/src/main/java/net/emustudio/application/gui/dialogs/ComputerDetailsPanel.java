/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import net.emustudio.application.gui.schema.Element;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.emulib.plugin.PluginDescriptor;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.net.URI;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Consumer;

import static net.emustudio.application.gui.dialogs.DialogParts.addRow;

/**
 * Shows what a computer and its plugins are, and the settings of the plugins as they are in the configuration. Nothing
 * can be edited here.
 */
final class ComputerDetailsPanel extends JPanel implements Scrollable {
    private static final int KEY_WIDTH = 180;
    private static final int MIN_ROW_HEIGHT = 26;
    private static final int GAP = 10;

    private final JPanel rows = new JPanel();
    private final Consumer<URI> openDocumentation;

    /**
     * @param openDocumentation opens the address of the user documentation
     */
    ComputerDetailsPanel(Consumer<URI> openDocumentation) {
        super(new BorderLayout());
        this.openDocumentation = Objects.requireNonNull(openDocumentation);
        rows.setLayout(new BoxLayout(rows, BoxLayout.PAGE_AXIS));
        setBorder(BorderFactory.createEmptyBorder(4, GAP, GAP, GAP));
        add(rows, BorderLayout.NORTH);
    }

    /**
     * Shows a computer.
     *
     * @param schema schema of the computer; null to show nothing
     */
    void showComputer(Schema schema) {
        rows.removeAll();
        if (schema != null) {
            ComputerConfig computer = schema.getComputerConfig();
            addRow(rows, DialogParts.heading(computer.getName()), 6);
            computer.getDescription().ifPresent(this::addDescription);
            computer.getDocumentationUrl().ifPresent(this::addDocumentation);
            schema.getAllElements().forEach(plugin -> addPlugin(schema, plugin));
        }
        rows.revalidate();
        rows.repaint();
    }

    private void addDescription(String text) {
        JTextArea description = DialogParts.wrappedText(text);
        description.setBorder(BorderFactory.createEmptyBorder()); // aligns the text with headings
        addRow(rows, description, 6);
    }

    private void addDocumentation(URI url) {
        JButton button = new JButton("User documentation");
        button.setToolTipText(url.toString());
        button.addActionListener(e -> openDocumentation.accept(url));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        buttons.add(button);
        addRow(rows, buttons, 8);
    }

    private void addPlugin(Schema schema, Element plugin) {
        Optional<PluginDescriptor> descriptor = schema.getDescriptor(plugin);
        String title = DialogParts.nameOf(plugin.getPluginType()) + " \u00b7 "
                + descriptor.map(PluginDescriptor::getTitle).orElse(plugin.getPluginName());
        JLabel heading = new JLabel(title);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD));
        addRow(rows, heading, 11);
        descriptor.flatMap(PluginDescriptor::getDescription).ifPresent(this::addDescription);
        descriptor.flatMap(PluginDescriptor::getDocumentationUrl).ifPresent(this::addDocumentation);
        schema.getDescriptorProblem(plugin).ifPresent(problem -> addDescription("\u26a0 " + problem));
        addRow(rows, createSettings(title, plugin), 6);
    }

    private static JTable createSettings(String title, Element plugin) {
        DefaultTableModel model = new DefaultTableModel(0, 2) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        model.addRow(new Object[]{"name", plugin.getPluginName()});
        model.addRow(new Object[]{"path", plugin.getPluginFileName()});
        addSettings(model, "", plugin.getPluginSettings());

        JTable table = new JTable(model) {
            @Override
            public String getToolTipText(MouseEvent e) {
                int row = rowAtPoint(e.getPoint());
                return (row < 0) ? null : String.valueOf(getValueAt(row, 1));
            }
        };
        table.getAccessibleContext().setAccessibleName(title);
        table.setRowHeight(Math.max(MIN_ROW_HEIGHT, table.getFontMetrics(table.getFont()).getHeight() + 4));
        TableColumn keys = table.getColumnModel().getColumn(0);
        keys.setPreferredWidth(KEY_WIDTH);
        keys.setMaxWidth(KEY_WIDTH);
        return table;
    }

    private static void addSettings(DefaultTableModel model, String prefix, UnmodifiableConfig settings) {
        new TreeMap<>(settings.valueMap()).forEach((key, value) -> {
            if (value instanceof UnmodifiableConfig) {
                addSettings(model, prefix + key + ".", (UnmodifiableConfig) value);
            } else {
                model.addRow(new Object[]{prefix + key, value});
            }
        });
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
        return 16;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
        return visible.height;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true; // the description wraps
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return getParent() != null && getParent().getHeight() > getPreferredSize().height;
    }
}
