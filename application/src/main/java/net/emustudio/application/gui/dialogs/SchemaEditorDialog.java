/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.formdev.flatlaf.FlatClientProperties;
import net.emustudio.application.gui.NumberSpinner;
import net.emustudio.application.gui.schema.ConnectionLine;
import net.emustudio.application.gui.schema.DrawingPanel;
import net.emustudio.application.gui.schema.DrawingPanel.Tool;
import net.emustudio.application.gui.schema.Element;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.settings.SettingsDialog;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.ui.swing.SwingContent;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Edits the schema of a computer: installed plugins are on the left, the schema is in the middle and details of the
 * selected plugin, or of the computer if no plugin is selected, are on the right.
 */
public final class SchemaEditorDialog {
    private static final Logger LOGGER = LoggerFactory.getLogger(SchemaEditorDialog.class);
    private static final Dimension SIZE = new Dimension(1260, 770);
    private static final Dimension MIN_SIZE = new Dimension(1130, 480);
    private static final int DETAILS_WIDTH = 350;
    private static final int MIN_GRID_GAP = 5;
    private static final int MAX_GRID_GAP = 250;
    private static final double ZOOM_STEP = 1.25;
    // the button is not the default one, because Enter in other fields must not close the editor
    private static final String PRIMARY_BUTTON = "background: $Button.default.background;"
            + " foreground: $Button.default.foreground; borderColor: $Button.default.borderColor;"
            + " hoverBackground: $Button.default.hoverBackground; hoverBorderColor: $Button.default.hoverBorderColor;"
            + " pressedBackground: $Button.default.pressedBackground";

    private final GUI gui;
    private final Schema schema;
    private final Dialogs dialogs;

    private final Window window;
    private final DrawingPanel canvas;
    private final JScrollPane workspace;
    private final PluginLibraryPanel library = new PluginLibraryPanel(this::choosePlace);
    private final ComputerPropertiesPanel computer;
    private final PluginDetailsPanel details;
    private final JScrollPane detailsScroll;
    private final Sidebar sidebar;
    private final ButtonGroup tools = new ButtonGroup();
    private final JButton zoomLevel = new JButton("100%");

    /**
     * Creates the dialog. It must run in the event dispatch thread.
     *
     * @param gui     makes the window
     * @param schema  edited schema
     * @param dialogs shows messages
     */
    public SchemaEditorDialog(GUI gui, Schema schema, Dialogs dialogs) {
        this.gui = Objects.requireNonNull(gui);
        this.schema = Objects.requireNonNull(schema);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.canvas = new DrawingPanel(schema);
        this.workspace = DialogParts.borderlessScroll(canvas, 24);
        this.computer = new ComputerPropertiesPanel(schema.getComputerConfig());
        this.details = new PluginDetailsPanel(schema, computer, this::openSettings, canvas::repaint);
        this.detailsScroll = DialogParts.borderlessScroll(details, 16);
        this.sidebar = new Sidebar("details", details.getTitle(), detailsScroll);

        this.window = gui.dialog("Schema Editor \u00b7 " + schema.getComputerConfig().getName());
        setupCanvas();
        SwingContent.add(window, createContent()).grow();
        library.load();
    }

    /**
     * Shows the dialog and waits until the user closes it.
     */
    public void show() {
        window.show();
    }

    private void setupCanvas() {
        canvas.setFocusable(true);
        canvas.getAccessibleContext().setAccessibleName("Computer schema");
        canvas.setInteractionGuard(details::stopEditing);
        canvas.onInteraction(this::showSelected);
        canvas.addToolListener(this::clearTool);
        canvas.addElementOpenListener(element -> {
            openSettings(element);
            showSelected();
        });
        canvas.addLineOpenListener(this::openConnection);
        canvas.setTransferHandler(new CanvasDrop());
    }

    private JComponent createContent() {
        JPanel content = new JPanel(new BorderLayout());
        content.setPreferredSize(SIZE);
        content.add(createHeader(), BorderLayout.NORTH);

        Sidebar plugins = new Sidebar("plugins", DialogParts.heading("Plugins"), library);
        JPanel center = new JPanel(new BorderLayout());
        center.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, DialogParts.separatorColor()));
        center.add(createCanvasTools(), BorderLayout.NORTH);
        center.add(workspace, BorderLayout.CENTER);

        JPanel columns = new JPanel(new BorderLayout());
        columns.add(plugins, BorderLayout.WEST);
        columns.add(createSplit(center), BorderLayout.CENTER);
        content.add(columns, BorderLayout.CENTER);

        // Escape of the editor goes before the one which closes the window; unsaved changes would be lost
        bindKey(content, KeyEvent.VK_ESCAPE, this::clearTool);
        bindKey(content, KeyEvent.VK_DELETE, this::deleteSelected);
        content.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && content.isShowing()) {
                SwingUtilities.getWindowAncestor(content).setMinimumSize(MIN_SIZE);
                SwingUtilities.invokeLater(this::fit);
                canvas.requestFocusInWindow();
            }
        });
        return content;
    }

    private JComponent createSplit(JComponent center) {
        detailsScroll.setPreferredSize(new Dimension(DETAILS_WIDTH, 0));
        sidebar.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, DialogParts.separatorColor()));

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, center, sidebar);
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setResizeWeight(1);
        split.setContinuousLayout(true);
        sidebar.addPropertyChangeListener(Sidebar.EXPANDED, e -> {
            if (!sidebar.isExpanded()) {
                detailsScroll.setPreferredSize(new Dimension(detailsScroll.getWidth(), 0));
            }
            int location = split.getWidth() - split.getDividerSize() - sidebar.getPreferredSize().width;
            split.setDividerLocation(Math.max(split.getMinimumDividerLocation(), location));
            split.setEnabled(sidebar.isExpanded());
        });
        return split;
    }

    private JComponent createHeader() {
        JButton save = new JButton("Save & Close");
        save.setToolTipText("Save and close the schema editor");
        save.putClientProperty(FlatClientProperties.STYLE, PRIMARY_BUTTON);
        save.addActionListener(e -> save());

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 12, 0));
        actions.add(save);

        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, DialogParts.separatorColor()),
                BorderFactory.createEmptyBorder(8, 10, 8, 0)
        ));
        header.add(DialogParts.heading(schema.getComputerConfig().getName()), BorderLayout.CENTER);
        header.add(actions, BorderLayout.LINE_END);
        return header;
    }

    private JComponent createCanvasTools() {
        JToggleButton bothDirections = DialogParts.iconToggle(
                "bidirection", "New connections go in both directions: each plugin uses contexts of the other one"
        );
        bothDirections.addActionListener(e -> canvas.setFutureLineDirection(bothDirections.isSelected()));

        int gap = Math.max(MIN_GRID_GAP, schema.getSchemaGridGap());
        NumberSpinner spacing = new NumberSpinner(gap, MIN_GRID_GAP, Math.max(gap, MAX_GRID_GAP));
        spacing.setToolTipText("Grid spacing");
        spacing.getAccessibleContext().setAccessibleName("Grid spacing");
        spacing.setEnabled(schema.useSchemaGrid());
        spacing.addChangeListener(e -> canvas.setGridGap(spacing.getNumber()));
        JToggleButton grid = DialogParts.iconToggle("grid", "Align plugins to a grid");
        grid.setSelected(schema.useSchemaGrid());
        grid.addActionListener(e -> {
            canvas.setUsingGrid(grid.isSelected());
            canvas.setGridGap(spacing.getNumber());
            spacing.setEnabled(grid.isSelected());
        });

        JToolBar actions = DialogParts.toolbar(SwingConstants.HORIZONTAL);
        actions.add(createTool(
                "connection", "Draw a connection from a plugin to the one whose context it uses", Tool.TOOL_CONNECTION
        ));
        actions.add(bothDirections);
        actions.addSeparator();
        actions.add(createTool("delete", "Delete a plugin or a connection by a click", Tool.TOOL_DELETE));
        actions.addSeparator();
        actions.add(grid);
        actions.add(Box.createHorizontalStrut(4));
        actions.add(spacing);
        actions.addSeparator();
        addZoom(actions);

        JLabel title = DialogParts.heading("Computer schema");
        title.setMinimumSize(new Dimension(0, title.getPreferredSize().height));
        JPanel panel = new JPanel(new BorderLayout(3, 0));
        panel.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 8));
        panel.add(title, BorderLayout.CENTER);
        panel.add(actions, BorderLayout.LINE_END);
        return panel;
    }

    private void addZoom(JToolBar toolbar) {
        zoomLevel.setToolTipText("Show in the original size");
        zoomLevel.addActionListener(e -> zoom(1));
        toolbar.add(createButton("zoom-out", "Zoom out", () -> zoom(canvas.getZoom() / ZOOM_STEP)));
        toolbar.add(zoomLevel);
        toolbar.add(createButton("zoom-in", "Zoom in", () -> zoom(canvas.getZoom() * ZOOM_STEP)));
        toolbar.add(createButton("zoom-fit", "Fit the computer schema", this::fit));
        // it does not change its size with the number
        zoomLevel.setText("888%");
        zoomLevel.setPreferredSize(zoomLevel.getPreferredSize());
        zoomLevel.setText("100%");
    }

    private JToggleButton createTool(String icon, String tooltip, Tool tool) {
        JToggleButton button = DialogParts.iconToggle(icon, tooltip);
        button.addActionListener(e -> {
            library.clearSelection();
            canvas.setPlacement(null);
            canvas.setTool(tool);
            canvas.requestFocusInWindow();
        });
        tools.add(button);
        return button;
    }

    private static JButton createButton(String icon, String tooltip, Runnable action) {
        JButton button = DialogParts.iconButton(icon, tooltip);
        button.addActionListener(e -> action.run());
        return button;
    }

    private static void bindKey(JComponent component, int keyCode, Runnable action) {
        component.registerKeyboardAction(
                e -> action.run(), KeyStroke.getKeyStroke(keyCode, 0), JComponent.WHEN_IN_FOCUSED_WINDOW
        );
    }

    private void choosePlace(PluginLibraryPanel.Item item) {
        if (item == null) {
            canvas.setPlacement(null);
        } else {
            tools.clearSelection();
            canvas.setPlacement(point -> place(item, point));
        }
    }

    private void place(PluginLibraryPanel.Item item, Point point) {
        clearTool();
        List<Element> before = schema.getAllElements();
        String file = item.entry.getFileName();
        PluginDescriptor descriptor = item.entry.getDescriptor().orElseThrow();
        schema.addElement(item.type, point, file, descriptor);
        schema.deselectAll();
        schema.getAllElements().stream()
                .filter(element -> !before.contains(element))
                .forEach(element -> element.setSelected(true));
        showSelected();
        canvas.repaint();
    }

    private void showSelected() {
        details.showElement(schema.getAllElements().stream().filter(Element::isSelected).findFirst().orElse(null));
    }

    private void clearTool() {
        tools.clearSelection();
        library.clearSelection();
        canvas.setPlacement(null);
    }

    private void deleteSelected() {
        Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        boolean editing = focus instanceof JTextComponent
                || (focus != null && SwingUtilities.isDescendingFrom(focus, details));
        if (!editing && details.stopEditing()) {
            clearTool();
            schema.deleteSelected();
            showSelected();
            canvas.repaint();
        }
    }

    private void openConnection(ConnectionLine line) {
        new ConnectionDialog(
                gui, line, schema.getDescriptor(line.getFrom()), schema.getDescriptor(line.getTo()), canvas::repaint
        ).show();
        showSelected();
    }

    private void openSettings(Element element) {
        Optional<PluginDescriptor> found = schema.getDescriptor(element);
        if (found.isEmpty()) {
            dialogs.showError(
                    String.join("\n", schema.getProblems().getOrDefault(element, List.of())), "Plugin settings"
            );
            return;
        }
        PluginDescriptor descriptor = found.get();
        if (descriptor.getSettings().isEmpty() && !element.canHaveWindow()) {
            dialogs.showInfo("Plugin " + descriptor.getTitle() + " has no settings.", "Plugin settings");
            return;
        }
        SettingsDialog.Plugin settings = new SettingsDialog.Plugin(
                descriptor.getTitle(), descriptor, new PluginSettingsImpl(descriptor, element.getPluginSettings()),
                Optional.of(element.getWindowOptions()).filter(options -> element.canHaveWindow())
        );
        new SettingsDialog(gui, List.of(settings), () -> {
        }, dialogs).show();
    }

    private void save() {
        if (!details.stopEditing()) {
            return;
        }
        if (!computer.checkInput()) {
            schema.deselectAll();
            canvas.repaint();
            showSelected();
            sidebar.setExpanded(true);
            computer.focusDocumentation();
            return;
        }
        try {
            computer.save();
            schema.save();
        } catch (RuntimeException e) {
            LOGGER.error("Could not save the schema", e);
            dialogs.showError("Could not save the schema: " + e.getMessage(), "Schema Editor");
            return;
        }
        window.close();
    }

    private void fit() {
        canvas.fit(workspace.getViewport().getExtentSize());
        workspace.getViewport().setViewPosition(new Point());
        showZoom();
    }

    private void zoom(double zoom) {
        canvas.setZoom(zoom);
        showZoom();
    }

    private void showZoom() {
        zoomLevel.setText(Math.round(canvas.getZoom() * 100) + "%");
    }

    private final class CanvasDrop extends TransferHandler {

        @Override
        public boolean canImport(TransferSupport support) {
            return support.isDrop() && support.isDataFlavorSupported(PluginLibraryPanel.PLUGIN);
        }

        @Override
        public boolean importData(TransferSupport support) {
            if (!canImport(support) || !details.stopEditing()) {
                return false;
            }
            try {
                Object item = support.getTransferable().getTransferData(PluginLibraryPanel.PLUGIN);
                place((PluginLibraryPanel.Item) item, canvas.schemaPoint(support.getDropLocation().getDropPoint()));
                return true;
            } catch (UnsupportedFlavorException | IOException e) {
                LOGGER.error("Could not place the dragged plugin", e);
                return false;
            }
        }
    }
}
