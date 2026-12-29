/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.schema.ConnectionLine;
import net.emustudio.application.gui.schema.Element;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.settings.SettingsTable;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.emulib.plugin.PluginDescriptor;

import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static net.emustudio.application.gui.dialogs.DialogParts.addRow;

/**
 * Shows a plugin of the schema and edits its settings and connections. If no plugin is selected, edits the computer.
 */
final class PluginDetailsPanel extends JPanel implements Scrollable {
    private static final String NO_PLUGIN = "Computer";

    private final Schema schema;
    private final JComponent computer;
    private final Runnable onChange;
    private final JLabel title = DialogParts.heading(NO_PLUGIN);
    private final SettingsTable settings;
    private final JPanel rows = createRows();
    private final JPanel problems = createRows();
    private ConnectionsTable connections;
    private Element element;

    /**
     * @param schema       schema with the plugins
     * @param computer     shown when no plugin is selected
     * @param openSettings opens the settings dialog of a plugin
     * @param onChange     called when a connection is changed or removed
     */
    PluginDetailsPanel(Schema schema, JComponent computer, Consumer<Element> openSettings, Runnable onChange) {
        super(new BorderLayout());
        this.schema = Objects.requireNonNull(schema);
        this.computer = Objects.requireNonNull(computer);
        this.onChange = Objects.requireNonNull(onChange);
        this.settings = new SettingsTable(() -> openSettings.accept(element));
        setBorder(BorderFactory.createEmptyBorder(0, 10, 10, 10));
        add(rows, BorderLayout.NORTH);
        showElement(null);
    }

    /**
     * @return label with the name of the shown plugin; it is not in this panel
     */
    JLabel getTitle() {
        return title;
    }

    Optional<Element> getElement() {
        return Optional.ofNullable(element);
    }

    /**
     * Shows a plugin. Unfinished editing is cancelled.
     *
     * @param element element of the plugin; null to show the computer
     */
    void showElement(Element element) {
        this.element = element;
        rows.removeAll();
        connections = null;
        if (element == null) {
            title.setText(NO_PLUGIN);
            title.setToolTipText(null);
            addRow(rows, computer, 0);
        } else {
            Optional<PluginDescriptor> descriptor = schema.getDescriptor(element);
            title.setText(descriptor.map(PluginDescriptor::getTitle).orElse(element.getPluginFileName()));
            title.setToolTipText(title.getText());
            addRow(rows, DialogParts.wrappedText(
                    element.getPluginFileName() + " \u00b7 " + DialogParts.nameOf(element.getPluginType())
            ), 0);
            descriptor.flatMap(PluginDescriptor::getDescription)
                    .ifPresent(text -> addRow(rows, DialogParts.wrappedText(text), 5));
            addRow(rows, DialogParts.heading("Settings"), 12);
            boolean hasSettings = descriptor.filter(d -> !d.getSettings().isEmpty()).isPresent();
            if (!hasSettings) {
                addRow(rows, DialogParts.wrappedText("The plugin has no settings."), 5);
            }
            if (hasSettings || (descriptor.isPresent() && element.canHaveWindow())) {
                settings.showSettings(
                        descriptor.get(), new PluginSettingsImpl(descriptor.get(), element.getPluginSettings())
                );
                addRow(rows, settings, 5);
            } else {
                settings.showSettings(null, null);
            }
            addRow(rows, new JSeparator(), 10);
            addRow(rows, DialogParts.heading("Connections"), 5);
            showConnections();
            addRow(rows, problems, 5);
            showProblems();
        }
        rows.revalidate();
        rows.repaint();
    }

    /**
     * Finishes editing in the tables.
     *
     * @return false if an edited value is invalid
     */
    boolean stopEditing() {
        return settings.stopEditing() && (connections == null || connections.stopEditing());
    }

    private void showConnections() {
        List<ConnectionLine> lines = schema.getConnectionLines().stream()
                .filter(line -> line.containsElement(element))
                .collect(Collectors.toList());
        if (lines.isEmpty()) {
            addRow(rows, DialogParts.wrappedText("The plugin is not connected."), 5);
            return;
        }
        connections = new ConnectionsTable(lines, () -> {
            showProblems();
            onChange.run();
        });
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createLineBorder(DialogParts.separatorColor()));
        panel.add(connections.getTableHeader(), BorderLayout.NORTH);
        panel.add(connections, BorderLayout.CENTER);
        addRow(rows, panel, 5);

        JButton remove = new JButton("Remove");
        remove.setToolTipText("Remove the selected connection");
        remove.setEnabled(false);
        remove.addActionListener(e -> connections.getSelectedConnection().ifPresent(this::removeConnection));
        connections.getSelectionModel().addListSelectionListener(
                e -> remove.setEnabled(connections.getSelectedRow() >= 0)
        );
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        buttons.add(remove);
        addRow(rows, buttons, 5);
    }

    private void removeConnection(ConnectionLine line) {
        schema.removeConnectionLine(line);
        showElement(element);
        onChange.run();
    }

    private void showProblems() {
        problems.removeAll();
        for (String problem : schema.getProblems().getOrDefault(element, List.of())) {
            addRow(problems, DialogParts.wrappedText("\u26a0 " + problem), 5);
        }
        problems.revalidate();
        problems.repaint();
    }

    private static JPanel createRows() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.PAGE_AXIS));
        return panel;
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
        return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return getParent() != null && getParent().getHeight() > getPreferredSize().height;
    }
}
