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
import net.emustudio.application.settings.PluginConnection;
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
import static net.emustudio.emulib.application.ContextPool.DEFAULT_PORT;

public class SchemaEditorDialog extends DialogBase {
    private static final Logger LOGGER = LoggerFactory.getLogger(SchemaEditorDialog.class);

    private final Schema schema;
    private final Dialogs dialogs;
    private final EmuStudioGui gui;
    private final DrawingPanel canvas;
    private final PluginLibraryPanel library;
    private final SchemaSettingsPanel settings;
    private final JScrollPane workspace;
    private final JPanel detailsContents;
    private final JScrollPane details;
    private final JLabel detailsHeading = heading("Select a plugin");
    private final Sidebar pluginsSidebar;
    private final Sidebar detailsSidebar;
    private final JLabel zoomLevel = new JLabel("100%");
    private final JToggleButton wireTool = new JToggleButton("Wire");
    private final JToggleButton deleteTool = new JToggleButton("Delete");
    private final ButtonGroup modes = new ButtonGroup();
    private final JCheckBox bothDirections = new JCheckBox("Both directions");

    private PluginCatalog catalog;
    private Element selected;
    private ConnectionLine selectedConnection;
    private SchemaConnectionsTable connectionTable;
    private Element editedSettings;
    private Lookup providerRequest;
    private ProviderChoice preview;
    private List<Element> registrationOrder = List.of();
    private Map<String, ContextResolver.Node> nodes = Map.of();
    private ContextResolver resolver = new ContextResolver(List.of(), (from, to) -> false);

    public SchemaEditorDialog(JDialog parent, Schema schema, Dialogs dialogs, EmuStudioGui gui) {
        super(parent, "Schema Editor · " + schema.getComputerConfig().getName(), true);
        this.schema = Objects.requireNonNull(schema);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.gui = gui;
        this.canvas = new DrawingPanel(schema);
        this.settings = new SchemaSettingsPanel(gui, dialogs);
        this.workspace = gui.scrollPane(canvas);
        this.detailsContents = gui.panel("insets 0 10 10 10, fillx, wrap 1", "[0, grow, fill]", "[]");
        this.details = gui.scrollPane(detailsContents);
        this.library = new PluginLibraryPanel(this::armPlugin, this::clearScope);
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
        canvas.setInteractionGuard(this::commitEditing);
        canvas.onInteraction(this::canvasChanged);
        canvas.addToolListener(this::clearTool);
        canvas.setTransferHandler(new CanvasDrop());
        workspace.getHorizontalScrollBar().setUnitIncrement(24);
        workspace.getVerticalScrollBar().setUnitIncrement(24);

        details.setName("schemaDetails");
        details.setPreferredSize(new Dimension(350, 0));
        details.getHorizontalScrollBar().setUnitIncrement(16);
        details.getVerticalScrollBar().setUnitIncrement(16);
        detailsSidebar.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, separatorColor()));

        JPanel center = new JPanel(new BorderLayout());
        center.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, separatorColor()));
        center.add(canvasTools(), BorderLayout.NORTH);
        center.add(workspace, BorderLayout.CENTER);

        JSplitPane editorSplit = gui.splitPane(JSplitPane.HORIZONTAL_SPLIT, center, detailsSidebar, 1.0);
        editorSplit.setOneTouchExpandable(false);
        detailsSidebar.addPropertyChangeListener("expanded", event -> {
            if (!details.isVisible()) {
                details.setPreferredSize(new Dimension(details.getWidth(), 0));
            }
            int dividerLocation = editorSplit.getWidth() - editorSplit.getDividerSize()
                    - detailsSidebar.getPreferredSize().width;
            editorSplit.setDividerLocation(Math.max(editorSplit.getMinimumDividerLocation(), dividerLocation));
            editorSplit.setEnabled(details.isVisible());
        });

        JPanel columns = new JPanel(new BorderLayout());
        columns.add(pluginsSidebar, BorderLayout.WEST);
        columns.add(editorSplit, BorderLayout.CENTER);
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
                    && commitEditing()) {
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
        JLabel title = heading("Computer schema");
        title.setMinimumSize(new Dimension(0, title.getPreferredSize().height));
        tools.add(title, BorderLayout.CENTER);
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
                    library.showLoadFailure();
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
        resolver = new ContextResolver(registrationOrder.stream().map(this::node).collect(toList()),
                schema::allowsLookup, schema.getConnections());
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
        connectionTable = null;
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
                    : connections.getOrDefault(connectionKey(check.provider.id,
                    requirement.port().orElse(DEFAULT_PORT), check.providerPort), detailsContents);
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

        var table = new SchemaConnectionsTable(gui, lines, this::connectionsChanged, line -> {
            schema.removeConnectionLine(line);
            connectionsChanged();
        });
        connectionTable = table;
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
            String port = line.from() == selected ? line.fromPort() : line.toPort();
            PluginConnection connection = line.toPluginConnection();
            connection.connectedPort(requester, port).ifPresent(endpoint ->
                    connections.putIfAbsent(connectionKey(endpoint.pluginId, port, endpoint.portId), report));
            if (!line.isOrdinary()) {
                describePort(line.from(), line.fromPort()).ifPresent(message -> report.add(text(message)));
                describePort(line.to(), line.toPort()).ifPresent(message -> report.add(text(message)));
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

    private Optional<String> describePort(Element element, String port) {
        if (DEFAULT_PORT.equals(port)) {
            return Optional.empty();
        }
        Optional<PluginDescriptor> descriptor = entry(element).descriptor();
        if (descriptor.isEmpty()) {
            return Optional.empty();
        }
        PluginDescriptor metadata = descriptor.get();
        boolean declared = java.util.stream.Stream.concat(
                metadata.provides().orElse(List.of()).stream(), metadata.requires().orElse(List.of()).stream())
                .anyMatch(context -> context.port().filter(port::equals).isPresent());
        return !declared && metadata.provides().isPresent() && metadata.requires().isPresent()
                ? Optional.of(element.displayTitle() + " does not declare port " + port + ".") : Optional.empty();
    }

    private static String connectionKey(String peerId, String localPort, String remotePort) {
        return peerId + "/" + localPort + "/" + remotePort;
    }

    private void offerProvider(Lookup lookup, JPanel report, Map<String, JPanel> connections) {
        if (preview != null && preview.lookup.same(lookup)) {
            report.add(text("Preview " + lookup.consumer.displayTitle() + " → " + preview.label()));
            JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
            actions.add(button("Apply connection", "Apply the previewed connection", this::applyPreview));
            actions.add(button("Cancel", "Cancel the connection preview", () -> {
                if (commitEditing()) {
                    clearPreview();
                    updateDetails();
                }
            }));
            report.add(actions);
            return;
        }
        List<ProviderChoice> candidates = new ArrayList<>();
        for (Element provider : registrationOrder) {
            if (provider == lookup.consumer) {
                continue;
            }
            for (var result : resolver.candidates(lookup.consumer.getPluginId(), lookup.requirement, node(provider))) {
                if (result.status == Status.MATCH) {
                    candidates.add(new ProviderChoice(lookup, provider, result.providerPort));
                } else if (result.status == Status.MISMATCH) {
                    JPanel connection = connections.get(connectionKey(provider.getPluginId(),
                            lookup.requirement.port().orElse(DEFAULT_PORT), result.providerPort));
                    if (connection != null) {
                        connection.add(text(result.reason));
                    }
                }
            }
        }
        if (candidates.isEmpty()) {
            report.add(button("Find provider…", "Show library choices for this requirement", () -> findProvider(lookup)),
                    "align left");
        } else {
            JComboBox<String> choices = new JComboBox<>(candidates.stream().map(ProviderChoice::label).toArray(String[]::new));
            choices.getAccessibleContext().setAccessibleName("Provider for " + lookup.requirement.label());
            if (candidates.size() > 1) {
                report.add(choices, "growx");
            }
            report.add(button("Preview connection", "Highlight the provider and preview the connection",
                    () -> preview(candidates.get(choices.getSelectedIndex()))), "align left");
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
        return new ContextResolver(projected, schema::allowsLookup, schema.getConnections())
                .candidates(lookup.consumer.getPluginId(), lookup.requirement, candidate).get(0);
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
        }
    }

    private void place(PluginCatalog.Entry entry, Point point) {
        if (!library.canPlace(entry) || !commitEditing()) {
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
            var candidates = resolver.candidates(request.consumer.getPluginId(), request.requirement, node(placed));
            if (candidates.size() == 1 && candidates.get(0).status == Status.MATCH && (request.requirement.port().isPresent()
                    || !schema.allowsLookup(request.consumer.getPluginId(), placed.getPluginId()))) {
                preview(new ProviderChoice(request, placed, candidates.get(0).providerPort));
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

    private void preview(ProviderChoice choice) {
        if (!commitEditing()) {
            return;
        }
        var lookup = choice.lookup;
        String consumer = lookup.consumer.getPluginId();
        if (resolver.lookup(consumer, lookup.requirement).status == Status.MATCH
                || resolver.candidates(consumer, lookup.requirement, node(choice.provider)).stream()
                .noneMatch(candidate -> candidate.status == Status.MATCH && choice.providerPort.equals(candidate.providerPort))) {
            return;
        }
        preview = choice;
        canvas.showPreview(choice.lookup.consumer, choice.provider);
        canvas.scrollRectToVisible(canvas.viewBounds(choice.provider.getRectangle()));
        updateDetails();
    }

    private void applyPreview() {
        if (!commitEditing() || preview == null) {
            return;
        }
        var active = preview;
        schema.connectRequirement(active.lookup.consumer, active.provider,
                active.lookup.requirement.port().orElse(DEFAULT_PORT), active.providerPort);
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
            if (!commitEditing()) {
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
        if (!commitEditing()) {
            modes.clearSelection();
            return;
        }
        clearScope();
        clearPreview();
        if (tool == DrawingPanel.Tool.TOOL_CONNECTION) {
            wireTool.setSelected(true);
        } else {
            deleteTool.setSelected(true);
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

    private boolean commitEditing() {
        return (connectionTable == null || !connectionTable.isEditing() || connectionTable.getCellEditor().stopCellEditing())
                && settings.commitEditing();
    }

    private void save() {
        if (!commitEditing()) {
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
        private final JPanel header = new JPanel(new BorderLayout(6, 0));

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

        @Override
        public Dimension getMinimumSize() {
            Dimension minimum = super.getMinimumSize();
            Insets border = getInsets();
            Insets padding = header.getInsets();
            minimum.width = toggle.getPreferredSize().width + padding.left + padding.right + border.left + border.right;
            return minimum;
        }

        void setExpanded(boolean expanded) {
            boolean wasExpanded = content.isVisible();
            content.setVisible(expanded);
            title.setVisible(expanded);
            toggle.setIcon(expanded ? MINUS : PLUS);
            toggle.setToolTipText((expanded ? "Collapse " : "Expand ") + name);
            revalidate();
            repaint();
            firePropertyChange("expanded", wasExpanded, expanded);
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

    private static final class ProviderChoice {
        final Lookup lookup;
        final Element provider;
        final String providerPort;

        ProviderChoice(Lookup lookup, Element provider, String providerPort) {
            this.lookup = lookup;
            this.provider = provider;
            this.providerPort = providerPort;
        }

        String label() {
            return lookup.requirement.port().isPresent()
                    ? provider.displayTitle() + " · " + providerPort : provider.displayTitle();
        }
    }
}
