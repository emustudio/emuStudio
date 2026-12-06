/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.formdev.flatlaf.icons.FlatAbstractIcon;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.gui.schema.DrawingPanel;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.elements.ConnectionLine;
import net.emustudio.application.gui.schema.elements.Element;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.virtualcomputer.ContextResolver;
import net.emustudio.application.virtualcomputer.ContextResolver.Status;
import net.emustudio.application.virtualcomputer.PluginCatalog;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.PluginContext;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.ui.components.DialogBase;
import net.miginfocom.swing.MigLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;

import static java.util.stream.Collectors.toCollection;
import static java.util.stream.Collectors.toList;
import static net.emustudio.application.gui.dialogs.PluginLibraryPanel.heading;

public class SchemaEditorDialog extends DialogBase {
    private static final Logger LOGGER = LoggerFactory.getLogger(SchemaEditorDialog.class);
    private static final String DEFAULT_TOOL = "Select a plugin on the canvas or place one from the library.";

    private final Schema schema;
    private final Dialogs dialogs;
    private final DrawingPanel canvas;
    private final PluginLibraryPanel library;
    private final SchemaSettingsPanel settings;
    private final JScrollPane workspace;
    private final DetailsColumn detailsContents = new DetailsColumn();
    private final JScrollPane details;
    private final JLabel detailsHeading = heading("Select a plugin");
    private final Sidebar pluginsSidebar;
    private final Sidebar detailsSidebar;
    private final JLabel toolStatus = new JLabel(DEFAULT_TOOL);
    private final JLabel zoomLevel = new JLabel("100%");
    private final JToggleButton wireTool = new JToggleButton("Wire");
    private final JToggleButton deleteTool = new JToggleButton("Delete");
    private final ButtonGroup modes = new ButtonGroup();
    private final JCheckBox bothDirections = new JCheckBox("Both directions");

    private PluginCatalog catalog;
    private Element selected;
    private ConnectionLine selectedConnection;
    private Element editedSettings;
    private Lookup providerRequest;
    private Preview preview;
    private List<Element> registrationOrder = List.of();
    private Map<String, ContextResolver.Node> nodes = Map.of();
    private ContextResolver resolver = new ContextResolver(List.of(), (from, to) -> false);

    public SchemaEditorDialog(JDialog parent, Schema schema, Dialogs dialogs, EmuStudioGui gui) {
        super(parent, "Schema Editor · " + schema.getComputerConfig().getName(), true);
        this.schema = Objects.requireNonNull(schema);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.canvas = new DrawingPanel(schema);
        this.settings = new SchemaSettingsPanel(gui);
        this.workspace = new JScrollPane(canvas);
        this.details = new JScrollPane(detailsContents);
        this.library = new PluginLibraryPanel(this::armPlugin, this::showStatus, this::clearScope);
        this.pluginsSidebar = new Sidebar("plugins", heading("Plugins"), library, gui);
        this.detailsSidebar = new Sidebar("details", detailsHeading, details, gui);
        buildContent();
        loadPlugins();
    }

    public Schema getSchema() {
        return schema;
    }

    @Override
    protected boolean shouldCloseOnEscape() {
        return false;
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel root = new JPanel(new BorderLayout());
        root.setPreferredSize(new Dimension(1260, 770));
        root.add(header(), BorderLayout.NORTH);

        canvas.setName("schemaCanvas");
        canvas.setFocusable(true);
        canvas.getAccessibleContext().setAccessibleName("Computer schema canvas");
        canvas.addMouseListener(canvas);
        canvas.addMouseMotionListener(canvas);
        canvas.setInteractionGuard(settings::commitEditing);
        canvas.onInteraction(this::canvasChanged);
        canvas.addToolListener(this::clearTool);
        canvas.setTransferHandler(new CanvasDrop());
        workspace.getHorizontalScrollBar().setUnitIncrement(24);
        workspace.getVerticalScrollBar().setUnitIncrement(24);
        workspace.setBorder(BorderFactory.createEmptyBorder());

        details.setName("schemaDetails");
        details.setPreferredSize(new Dimension(350, 0));
        details.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        details.setBorder(BorderFactory.createEmptyBorder());
        details.getVerticalScrollBar().setUnitIncrement(16);
        detailsSidebar.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, separatorColor()));

        JPanel center = new JPanel(new BorderLayout());
        center.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, separatorColor()));
        center.add(canvasTools(), BorderLayout.NORTH);
        center.add(workspace, BorderLayout.CENTER);
        toolStatus.setName("schemaToolStatus");
        toolStatus.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, separatorColor()),
                BorderFactory.createEmptyBorder(5, 10, 5, 10)));
        center.add(toolStatus, BorderLayout.SOUTH);

        JPanel columns = new JPanel(new BorderLayout());
        columns.add(pluginsSidebar, BorderLayout.WEST);
        columns.add(center, BorderLayout.CENTER);
        columns.add(detailsSidebar, BorderLayout.EAST);
        root.add(columns, BorderLayout.CENTER);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent event) {
                fit();
            }
        });
        bindKey(root, KeyEvent.VK_ESCAPE, "cancelSchemaTool", () -> {
            if (providerRequest != null) {
                clearScope();
            }
            clearTool();
        });
        bindKey(root, KeyEvent.VK_DELETE, "deleteSchemaSelection", () -> {
            Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            if (!(focus instanceof JTextComponent) && (focus == null || !settings.isAncestorOf(focus))
                    && settings.commitEditing()) {
                clearTool();
                schema.deleteSelected();
                canvasChanged();
                canvas.repaint();
            }
        });
        return root;
    }

    private JComponent header() {
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, separatorColor()),
                BorderFactory.createEmptyBorder(8, 10, 8, 10)));
        header.add(heading(schema.getComputerConfig().getName()), BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 5, 0));
        actions.add(button("−", "Zoom out", () -> zoom(canvas.zoom() / 1.25)));
        actions.add(zoomLevel);
        actions.add(button("+", "Zoom in", () -> zoom(canvas.zoom() * 1.25)));
        actions.add(button("Fit", "Fit the computer schema", this::fit));
        JButton save = button("Save & Close", "Save and close the Schema Editor", this::save);
        save.setName("schemaSave");
        actions.add(save);
        header.add(actions, BorderLayout.EAST);
        return header;
    }

    private JComponent canvasTools() {
        JPanel tools = new JPanel(new BorderLayout(3, 0));
        tools.setBorder(BorderFactory.createEmptyBorder(7, 10, 7, 8));
        tools.add(heading("Computer schema"), BorderLayout.WEST);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 4, 0));
        modes.add(wireTool);
        modes.add(deleteTool);
        wireTool.setToolTipText("Draw a connection from the requester to the provider");
        wireTool.addActionListener(event -> selectTool(DrawingPanel.Tool.TOOL_CONNECTION));
        deleteTool.addActionListener(event -> selectTool(DrawingPanel.Tool.TOOL_DELETE));
        bothDirections.addActionListener(event -> canvas.setFutureLineDirection(bothDirections.isSelected()));
        canvas.setFutureLineDirection(false);
        JCheckBox grid = new JCheckBox("Grid", schema.useSchemaGrid());
        int gridGap = Math.max(5, schema.getSchemaGridGap());
        JSpinner spacing = new JSpinner(new SpinnerNumberModel(gridGap, 5, Math.max(gridGap, 250), 1));
        spacing.setToolTipText("Grid spacing");
        spacing.getAccessibleContext().setAccessibleName("Grid spacing");
        spacing.setEnabled(grid.isSelected());
        grid.addActionListener(event -> {
            canvas.setUsingGrid(grid.isSelected());
            spacing.setEnabled(grid.isSelected());
        });
        spacing.addChangeListener(event -> canvas.setGridGap((int) spacing.getValue()));
        actions.add(wireTool);
        actions.add(bothDirections);
        actions.add(deleteTool);
        actions.add(grid);
        actions.add(spacing);
        tools.add(actions, BorderLayout.EAST);
        return tools;
    }

    private void loadPlugins() {
        Map<Path, PLUGIN_TYPE> referenced = new HashMap<>();
        schema.getAllElements().forEach(element -> referenced.put(path(element), element.getPluginType()));
        new SwingWorker<PluginCatalog, Void>() {
            @Override
            protected PluginCatalog doInBackground() {
                return PluginCatalog.load(referenced);
            }

            @Override
            protected void done() {
                if (!isDisplayable()) {
                    return;
                }
                try {
                    catalog = get();
                    library.setPlugins(catalog.library());
                    updateFeedback();
                } catch (ExecutionException failure) {
                    LOGGER.error("Cannot load the plugin library", failure.getCause());
                    showStatus("The plugin library could not be loaded.");
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void updateFeedback() {
        if (catalog == null) {
            return;
        }
        registrationOrder = schema.getAllElements();
        // VirtualComputer constructs compilers, CPUs, memory, and devices in that order.
        registrationOrder.sort(Comparator.comparing(Element::getPluginType));
        Map<String, ContextResolver.Node> current = new HashMap<>();
        for (Element element : registrationOrder) {
            var entry = entry(element);
            var descriptor = entry.descriptor();
            element.setDescriptorTitle(entry.title(), descriptor.isEmpty());
            current.put(element.getPluginId(), new ContextResolver.Node(element.getPluginId(),
                    element.displayTitle(), descriptor));
        }
        nodes = current;
        resolver = new ContextResolver(registrationOrder.stream().map(this::node).collect(toList()), schema::allowsLookup);
        Map<Element, String> warnings = new HashMap<>();
        for (Element element : registrationOrder) {
            var entry = entry(element);
            var descriptor = entry.descriptor().orElse(null);
            if (descriptor == null) {
                warnings.put(element, "Plugin unavailable · " + entry.filename() + " · " + entry.problem());
                continue;
            }
            if (hasDynamicContexts(descriptor)) {
                warnings.put(element, Status.UNVERIFIED.label());
            }
            for (PluginContext requirement : descriptor.requires().orElse(List.of())) {
                var check = resolver.lookup(element.getPluginId(), requirement);
                if (check.status == Status.MATCH || (requirement.optional() && check.status == Status.MISSING)) {
                    continue;
                }
                warnings.put(element, check.status.label());
                if (check.status != Status.UNVERIFIED) {
                    break;
                }
            }
        }
        canvas.setWarnings(warnings);
        updateDetails();
    }

    private void updateDetails() {
        detailsContents.removeAll();
        if (selected == null) {
            editedSettings = null;
            detailsHeading.setText("Select a plugin");
        } else {
            var entry = entry(selected);
            Optional<PluginDescriptor> descriptor = entry.descriptor();
            detailsHeading.setText(entry.title());
            detailsContents.add(text(entry.filename() + " · " + PluginCatalog.typeLabel(selected.getPluginType())));
            detailsContents.add(text(descriptor.map(PluginDescriptor::description).orElse(entry.problem())));
            detailsContents.add(heading("Settings"), "gaptop 7");
            if (editedSettings != selected) {
                settings.showSettings(selected.getPluginSettings(), descriptor.map(PluginDescriptor::settings).orElse(Map.of()));
                editedSettings = selected;
            }
            detailsContents.add(settings, "growx");
            detailsContents.add(new JSeparator(), "gaptop 5");
            detailsContents.add(heading("Connections"));
            showConnections(descriptor);
        }
        detailsContents.revalidate();
        detailsContents.repaint();
    }

    private static boolean hasDynamicContexts(PluginDescriptor descriptor) {
        return descriptor.provides().isEmpty() || descriptor.requires().isEmpty();
    }

    private void showLookups(PluginDescriptor descriptor, Map<String, JPanel> connections) {
        if (hasDynamicContexts(descriptor)) {
            detailsContents.add(status(Status.UNVERIFIED), "gaptop 3");
            detailsContents.add(text("Context availability or lookups depend on how this plugin runs."));
        }
        for (PluginContext requirement : descriptor.requires().orElse(List.of())) {
            var check = resolver.lookup(selected.getPluginId(), requirement);
            if (requirement.optional() && check.status == Status.MISSING) {
                continue;
            }
            JPanel report = check.provider == null ? detailsContents
                    : connections.getOrDefault(check.provider.id, detailsContents);
            if (check.status == Status.MATCH) {
                report.add(text(requirement.lookupDescription() + " → " + check.provider.title));
            } else {
                report.add(status(check.status), "gaptop 4");
                report.add(text(requirement.lookupDescription() + " · " + check.reason));
                offerProvider(new Lookup(selected, requirement), report, connections);
            }
        }
    }

    private void showConnections(Optional<PluginDescriptor> descriptor) {
        List<ConnectionLine> lines = schema.getConnectionLines().stream()
                .filter(line -> line.containsElement(selected)).collect(toList());
        if (lines.isEmpty()) {
            descriptor.ifPresent(value -> showLookups(value, Map.of()));
            return;
        }

        var table = new SchemaConnectionsTable(lines, this::connectionsChanged, line -> {
            schema.removeConnectionLine(line);
            connectionsChanged();
        });
        JPanel tablePanel = new JPanel(new BorderLayout());
        tablePanel.setBorder(BorderFactory.createLineBorder(separatorColor()));
        tablePanel.add(table.getTableHeader(), BorderLayout.NORTH);
        tablePanel.add(table, BorderLayout.CENTER);
        detailsContents.add(tablePanel);

        JPanel selectedReport = new JPanel(new BorderLayout());
        detailsContents.add(selectedReport, "hidemode 3");
        List<JPanel> reports = new ArrayList<>();
        Map<String, JPanel> connections = new HashMap<>();
        String requester = selected.getPluginId();
        for (ConnectionLine line : lines) {
            JPanel report = new JPanel(new MigLayout("insets 0, fillx, wrap 1, gapy 2", "[0, grow, fill]", "[]"));
            reports.add(report);
            String peer = (line.from() == selected ? line.to() : line.from()).getPluginId();
            if (line.allowsLookup(requester, peer)) {
                connections.putIfAbsent(peer, report);
            }
        }
        descriptor.ifPresent(value -> showLookups(value, connections));

        table.getSelectionModel().addListSelectionListener(event -> {
            int row = table.getSelectedRow();
            selectedConnection = row < 0 ? null : lines.get(row);
            JPanel report = row < 0 ? null : reports.get(row);
            boolean hasReport = report != null && report.getComponentCount() > 0;
            selectedReport.removeAll();
            if (hasReport) {
                selectedReport.add(report);
            }
            selectedReport.setVisible(hasReport);
            detailsContents.revalidate();
            detailsContents.repaint();
        });
        int initialRow = lines.indexOf(selectedConnection);
        if (initialRow < 0) {
            initialRow = reports.indexOf(reports.stream().filter(report -> report.getComponentCount() > 0)
                    .findFirst().orElse(reports.get(0)));
        }
        table.setRowSelectionInterval(initialRow, initialRow);
    }

    private void offerProvider(Lookup lookup, JPanel report, Map<String, JPanel> connections) {
        if (preview != null && preview.lookup.same(lookup)) {
            report.add(text("Preview " + lookup.consumer.displayTitle() + " → " + preview.provider.displayTitle()));
            JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
            actions.add(button("Apply connection", "Apply the previewed connection", this::applyPreview));
            actions.add(button("Cancel", "Cancel the connection preview", () -> {
                clearPreview();
                updateDetails();
            }));
            report.add(actions);
            return;
        }
        List<Element> candidates = new ArrayList<>();
        for (Element provider : registrationOrder) {
            if (provider == lookup.consumer) {
                continue;
            }
            var result = resolver.candidate(lookup.consumer.getPluginId(), lookup.requirement, node(provider));
            if (result.status == Status.MATCH) {
                candidates.add(provider);
            } else if (result.status == Status.MISMATCH) {
                JPanel connection = connections.get(provider.getPluginId());
                if (connection != null) {
                    connection.add(text(result.reason));
                }
            }
        }
        if (candidates.isEmpty()) {
            report.add(button("Find provider…", "Show library choices for this requirement", () -> findProvider(lookup)),
                    "align left");
        } else {
            JComboBox<String> choices = new JComboBox<>(candidates.stream().map(Element::displayTitle).toArray(String[]::new));
            if (candidates.size() > 1) {
                report.add(choices, "growx");
            }
            report.add(button("Preview connection", "Highlight the provider and preview the connection",
                    () -> preview(lookup, candidates.get(choices.getSelectedIndex()))), "align left");
        }
    }

    private void findProvider(Lookup lookup) {
        providerRequest = lookup;
        pluginsSidebar.setExpanded(true);
        library.showScope("Provider for " + lookup.requirement.label(), entry -> checkLibraryProvider(lookup, entry));
    }

    private ContextResolver.Result checkLibraryProvider(Lookup lookup, PluginCatalog.Entry entry) {
        Element existing = singletonOf(entry.type());
        if (existing == lookup.consumer) {
            return new ContextResolver.Result(Status.MISMATCH, null, "Placing this plugin would replace the requester.");
        }
        String id = existing == null ? "#library-provider" : existing.getPluginId();
        var candidate = new ContextResolver.Node(id, entry.title(), entry.descriptor());
        var projected = registrationOrder.stream().map(this::node).collect(toCollection(ArrayList::new));
        if (existing != null) {
            projected.set(registrationOrder.indexOf(existing), candidate);
        } else {
            int index = (int) registrationOrder.stream()
                    .takeWhile(element -> element.getPluginType().compareTo(entry.type()) <= 0).count();
            projected.add(index, candidate);
        }
        return new ContextResolver(projected, schema::allowsLookup)
                .candidate(lookup.consumer.getPluginId(), lookup.requirement, candidate);
    }

    private void clearScope() {
        providerRequest = null;
        library.showScope("", null);
        armPlugin(null);
    }

    private void armPlugin(PluginCatalog.Entry entry) {
        modes.clearSelection();
        canvas.setPlacement(entry == null ? null : point -> place(entry, point));
        if (entry != null) {
            clearPreview();
            showStatus("Click the canvas or drag to place " + entry.title() + ".");
        } else {
            showStatus(DEFAULT_TOOL);
        }
    }

    private void place(PluginCatalog.Entry entry, Point point) {
        if (!library.canPlace(entry) || !settings.commitEditing()) {
            return;
        }
        Lookup request = providerRequest;
        Element target = singletonOf(entry.type());
        Element placed = target == null ? schema.placePlugin(entry.type(), entry.filename(), point)
                : schema.replacePlugin(target, entry.filename(), point);
        clearScope();
        select(request == null ? placed : request.consumer);
        updateFeedback();
        if (request != null) {
            var result = resolver.candidate(request.consumer.getPluginId(), request.requirement, node(placed));
            if (result.status == Status.MATCH && !schema.allowsLookup(request.consumer.getPluginId(), placed.getPluginId())) {
                preview(request, placed);
            }
        }
        canvas.repaint();
    }

    private void select(Element element) {
        schema.deselectAll();
        selected = element;
        if (element != null) {
            element.setSelected(true);
        }
    }

    private void preview(Lookup lookup, Element provider) {
        preview = new Preview(lookup, provider);
        canvas.showPreview(lookup.consumer, provider);
        canvas.scrollRectToVisible(canvas.viewBounds(provider.getRectangle()));
        updateDetails();
    }

    private void applyPreview() {
        var active = preview;
        if (active == null) {
            return;
        }
        schema.connectRequirement(active.lookup.consumer, active.provider);
        connectionsChanged();
    }

    private void clearPreview() {
        preview = null;
        canvas.showPreview(null, null);
    }

    private void connectionsChanged() {
        clearPreview();
        updateFeedback();
        library.refreshScope();
        canvas.repaint();
    }

    private void canvasChanged() {
        Element selection = schema.getAllElements().stream().filter(Element::isSelected).findFirst().orElse(null);
        if (selected != selection) {
            if (!settings.commitEditing()) {
                select(selected);
                return;
            }
            clearPreview();
            if (providerRequest != null) {
                clearScope();
            }
        }
        selected = selection;
        updateFeedback();
    }

    private void selectTool(DrawingPanel.Tool tool) {
        if (!settings.commitEditing()) {
            modes.clearSelection();
            return;
        }
        clearScope();
        clearPreview();
        if (tool == DrawingPanel.Tool.TOOL_CONNECTION) {
            wireTool.setSelected(true);
            showStatus("Choose the requester, then the provider. Click the canvas to add a bend.");
        } else {
            deleteTool.setSelected(true);
            showStatus("Choose a plugin or connection to delete.");
        }
        canvas.setTool(tool, null);
        canvas.requestFocusInWindow();
    }

    private void clearTool() {
        library.clearSelection();
        armPlugin(null);
        clearPreview();
        if (catalog != null) {
            updateDetails();
        }
    }

    private void save() {
        if (!settings.commitEditing()) {
            return;
        }
        try {
            schema.save();
            dispose();
        } catch (RuntimeException failure) {
            LOGGER.error("Could not save computer schema", failure);
            dialogs.showError("Could not save computer schema. " + failure.getMessage(), "Save schema");
        }
    }

    private void fit() {
        canvas.fit(workspace.getViewport().getExtentSize());
        workspace.getViewport().setViewPosition(new Point());
        zoomLevel.setText(Math.round(canvas.zoom() * 100) + "%");
    }

    private void zoom(double value) {
        canvas.setZoom(value);
        zoomLevel.setText(Math.round(canvas.zoom() * 100) + "%");
    }

    private Element singletonOf(PLUGIN_TYPE type) {
        return type == PLUGIN_TYPE.DEVICE ? null : registrationOrder.stream()
                .filter(element -> element.getPluginType() == type).findFirst().orElse(null);
    }

    private ContextResolver.Node node(Element element) {
        return nodes.get(element.getPluginId());
    }

    private PluginCatalog.Entry entry(Element element) {
        return catalog.entry(path(element), element.getPluginType());
    }

    private static Path path(Element element) {
        return ConfigFiles.getAbsolutePluginPath(element.getPluginFileName(), element.getPluginType());
    }

    private void showStatus(String status) {
        toolStatus.setText(status);
        toolStatus.setToolTipText(status);
    }

    private static JTextArea text(String content) {
        JTextArea text = new JTextArea(content);
        text.setEditable(false);
        text.setFocusable(false);
        text.setOpaque(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setFont(UIManager.getFont("Label.font"));
        text.setColumns(22);
        return text;
    }

    private static JLabel status(Status status) {
        String icon = status == Status.UNVERIFIED ? "? " : "⚠ ";
        return heading(icon + status.label());
    }

    private static Color separatorColor() {
        Color separator = UIManager.getColor("Separator.foreground");
        return separator == null ? Color.GRAY : separator;
    }

    private static JButton button(String label, String accessibleName, Runnable action) {
        JButton button = new JButton(label);
        button.getAccessibleContext().setAccessibleName(accessibleName);
        button.setToolTipText(accessibleName);
        button.addActionListener(event -> action.run());
        return button;
    }

    private static void bindKey(JComponent component, int key, String name, Runnable action) {
        component.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key, 0), name);
        component.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                action.run();
            }
        });
    }

    private final class CanvasDrop extends TransferHandler {
        @Override
        public boolean canImport(TransferSupport support) {
            return support.isDrop() && support.isDataFlavorSupported(PluginLibraryPanel.PLUGIN);
        }

        @Override
        public boolean importData(TransferSupport support) {
            if (!canImport(support)) {
                return false;
            }
            try {
                var entry = (PluginCatalog.Entry) support.getTransferable().getTransferData(PluginLibraryPanel.PLUGIN);
                if (!library.canPlace(entry)) {
                    return false;
                }
                place(entry, canvas.schemaPoint(support.getDropLocation().getDropPoint()));
                return true;
            } catch (java.awt.datatransfer.UnsupportedFlavorException | java.io.IOException failure) {
                LOGGER.debug("Could not place the dragged plugin", failure);
                return false;
            }
        }
    }

    private static final class Sidebar extends JPanel {
        private static final Icon MINUS = toggleIcon(false);
        private static final Icon PLUS = toggleIcon(true);

        private final String name;
        private final JLabel title;
        private final JComponent content;
        private final JButton toggle;

        Sidebar(String name, JLabel title, JComponent content, EmuStudioGui gui) {
            super(new BorderLayout());
            this.name = name;
            this.title = title;
            this.content = content;
            toggle = gui.toolbarButton(new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent event) {
                    setExpanded(!content.isVisible());
                }
            });
            JPanel header = new JPanel(new BorderLayout(6, 0));
            header.setBorder(BorderFactory.createEmptyBorder(7, 10, 7, 8));
            header.add(title, BorderLayout.CENTER);
            header.add(toggle, BorderLayout.LINE_END);
            add(header, BorderLayout.NORTH);
            add(content, BorderLayout.CENTER);
            setExpanded(true);
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension preferred = super.getPreferredSize();
            if (content.isVisible()) {
                Insets insets = getInsets();
                preferred.width = content.getPreferredSize().width + insets.left + insets.right;
            }
            return preferred;
        }

        void setExpanded(boolean expanded) {
            content.setVisible(expanded);
            title.setVisible(expanded);
            toggle.setIcon(expanded ? MINUS : PLUS);
            toggle.setToolTipText((expanded ? "Collapse " : "Expand ") + name);
            revalidate();
            repaint();
        }

        private static Icon toggleIcon(boolean expand) {
            return new FlatAbstractIcon(12, 12, null) {
                @Override
                protected void paintIcon(Component component, Graphics2D graphics) {
                    graphics.setColor(component.getForeground());
                    graphics.fillRect(1, 5, 10, 2);
                    if (expand) {
                        graphics.fillRect(5, 1, 2, 10);
                    }
                }
            };
        }
    }

    private static final class DetailsColumn extends JPanel implements Scrollable {
        DetailsColumn() {
            super(new MigLayout("insets 0 10 10 10, fillx, wrap 1", "[0, grow, fill]", "[]"));
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle bounds, int axis, int direction) { return 16; }
        @Override public int getScrollableBlockIncrement(Rectangle bounds, int axis, int direction) { return bounds.height; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private static final class Lookup {
        final Element consumer;
        final PluginContext requirement;

        Lookup(Element consumer, PluginContext requirement) {
            this.consumer = consumer;
            this.requirement = requirement;
        }

        boolean same(Lookup other) {
            return consumer == other.consumer && requirement == other.requirement;
        }
    }

    private static final class Preview {
        final Lookup lookup;
        final Element provider;

        Preview(Lookup lookup, Element provider) {
            this.lookup = lookup;
            this.provider = provider;
        }
    }
}
