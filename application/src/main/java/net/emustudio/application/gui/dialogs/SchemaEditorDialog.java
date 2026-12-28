/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.Icons;
import net.emustudio.application.gui.schema.DrawingPanel;
import net.emustudio.application.gui.schema.DrawingPanel.Tool;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.elements.Element;
import net.emustudio.application.gui.settings.SettingsDialog;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.ui.swing.SwingContent;
import net.emustudio.application.virtualcomputer.PluginCatalog;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Slider;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Edits the schema of a computer. The schema is drawn directly in Swing; everything around it are widgets.
 */
public final class SchemaEditorDialog {
    private final static Logger LOGGER = LoggerFactory.getLogger(SchemaEditorDialog.class);
    private static final int MIN_GRID_GAP = 5;
    private static final int MAX_GRID_GAP = 100;

    private final GUI gui;
    private final Schema schema;
    private final Dialogs dialogs;

    private final Window window;
    private final DrawingPanel panel;
    private final List<Toggle> tools = new ArrayList<>();
    private final Choice<PluginCatalog.Entry> plugin;
    private final Slider gridGap;
    private Tool pluginTool = Tool.TOOL_NOTHING;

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
        this.panel = new DrawingPanel(schema);

        this.window = gui.dialog("Computer editor [" + schema.getComputerConfig().getName() + "]");
        addToolbar();
        Panel options = window.row();
        this.plugin = options.choice("Plugin:", List.<PluginCatalog.Entry>of()).grow()
                .tooltip("Select plug-in")
                .format(PluginChoices::text)
                .itemTooltip(PluginChoices::tooltip)
                .itemEnabled(entry -> !entry.isBroken())
                .onChange(this::usePlugin)
                .enabled(false);
        this.gridGap = options.slider("Grid size:", MIN_GRID_GAP, MAX_GRID_GAP)
                .value(Math.max(MIN_GRID_GAP, Math.min(MAX_GRID_GAP, schema.getSchemaGridGap())))
                .enabled(schema.useSchemaGrid())
                .onChange(gap -> {
                    panel.setGridGap(gap);
                    schema.setSchemaGridGap(gap);
                });
        SwingContent.add(window, createCanvas()).grow();
    }

    /**
     * Shows the dialog and waits until the user closes it.
     */
    public void show() {
        window.show();
    }

    private JComponent createCanvas() {
        panel.addMouseListener(panel);
        panel.addMouseMotionListener(panel);
        panel.addToolListener(this::unsetTool);
        panel.addElementOpenListener(this::openPluginSettings);
        panel.addLineOpenListener(line -> new ConnectionDialog(
                gui, line, schema.getDescriptor(line.getFrom()), schema.getDescriptor(line.getTo()), panel::repaint
        ).show());

        JScrollPane canvas = new JScrollPane(panel);
        canvas.getHorizontalScrollBar().setUnitIncrement(10);
        canvas.getVerticalScrollBar().setUnitIncrement(10);
        canvas.setPreferredSize(new Dimension(616, 341));
        // Escape of the canvas goes before the one which closes the window; unsaved changes would be lost
        bindKey(canvas, KeyEvent.VK_ESCAPE, () -> {
            panel.cancelDrawing();
            schema.select(-1, -1, 0, 0);
            panel.repaint();
        });
        bindKey(canvas, KeyEvent.VK_DELETE, () -> {
            panel.cancelDrawing();
            schema.deleteSelected();
            panel.repaint();
        });
        return canvas;
    }

    private static void bindKey(JComponent component, int keyCode, Runnable action) {
        component.registerKeyboardAction(
                e -> action.run(), KeyStroke.getKeyStroke(keyCode, 0), JComponent.WHEN_IN_FOCUSED_WINDOW
        );
    }

    private void addToolbar() {
        Toolbar toolbar = window.toolbar();
        toolbar.button("Save & Close", this::save).icon(Icons.icon("document-save.png"));
        toolbar.separator();
        addPluginTool(toolbar, PluginDescriptor.Type.COMPILER, Tool.TOOL_COMPILER, "compile.png", "Set compiler");
        addPluginTool(toolbar, PluginDescriptor.Type.CPU, Tool.TOOL_CPU, "cpu.gif", "Set CPU");
        addPluginTool(toolbar, PluginDescriptor.Type.MEMORY, Tool.TOOL_MEMORY, "ram.gif", "Set operating memory");
        addPluginTool(toolbar, PluginDescriptor.Type.DEVICE, Tool.TOOL_DEVICE, "device.png", "Add device");
        toolbar.separator();
        addTool(toolbar, "connection.png", "Add connection", () -> panel.setTool(Tool.TOOL_CONNECTION));
        toolbar.toggle("Bidirectional connection").icon(Icons.icon("bidirection.gif"))
                .on(true)
                .onChange(panel::setFutureLineDirection);
        toolbar.separator();
        addTool(
                toolbar, "edit-delete.png", "Delete component or connection", () -> panel.setTool(Tool.TOOL_DELETE)
        );
        toolbar.separator();
        toolbar.button("Plugin settings...", this::openSelectedPluginSettings)
                .tooltip("Settings of the selected plugin");
        toolbar.separator();
        toolbar.toggle("Set/unset using grid").icon(Icons.icon("grid_memory.gif"))
                .on(schema.useSchemaGrid())
                .onChange(this::useGrid);
    }

    private void addPluginTool(Toolbar toolbar, PluginDescriptor.Type type, Tool tool, String icon, String text) {
        addTool(toolbar, icon, text, () -> {
            pluginTool = tool;
            showPlugins(type);
        });
    }

    /**
     * Adds a switch which starts using a tool; another click stops it.
     */
    private void addTool(Toolbar toolbar, String icon, String text, Runnable useTool) {
        Toggle tool = toolbar.toggle(text).icon(Icons.icon(icon));
        tools.add(tool);
        tool.onChange(on -> {
            unsetTool();
            if (on) {
                tool.on(true);
                useTool.run();
            }
        });
    }

    private void unsetTool() {
        panel.setTool(Tool.TOOL_NOTHING);
        plugin.items(List.of()).enabled(false);
        tools.forEach(tool -> tool.on(false));
    }

    private void useGrid(boolean use) {
        panel.setUsingGrid(use);
        gridGap.enabled(use);
        schema.setSchemaGridGap(gridGap.getValue());
    }

    private void save() {
        schema.save();
        window.close();
    }

    private void showPlugins(PluginDescriptor.Type type) {
        try {
            List<PluginCatalog.Entry> plugins = PluginCatalog.list(ConfigFiles.getPluginDirectory(type), type);
            if (type == PluginDescriptor.Type.DEVICE) {
                plugins = PluginChoices.groupByCategory(plugins);
            }
            plugin.items(plugins).enabled(!plugins.isEmpty());
            plugin.getSelected().ifPresent(this::usePlugin);
        } catch (IOException e) {
            LOGGER.error("Could not list {} plugins", type, e);
        }
    }

    private void usePlugin(PluginCatalog.Entry entry) {
        panel.setTool(pluginTool, entry.getFileName(), entry.getDescriptor().orElseThrow());
    }

    private void openSelectedPluginSettings() {
        List<Element> selected = schema.getAllElements().stream()
                .filter(Element::isSelected)
                .collect(Collectors.toList());
        if (selected.size() != 1) {
            dialogs.showInfo("Select one plugin first. You can also double-click a plugin.", "Plugin settings");
        } else {
            openPluginSettings(selected.get(0));
        }
    }

    private void openPluginSettings(Element element) {
        PluginDescriptor descriptor;
        try {
            descriptor = PluginDescriptor.fromJar(
                    ConfigFiles.getAbsolutePluginPath(element.getPluginFileName(), element.getPluginType())
            );
        } catch (IllegalArgumentException e) {
            LOGGER.error("Could not read plugin {}", element.getPluginFileName(), e);
            dialogs.showError("Could not read plugin " + element.getPluginName() + ": " + e.getMessage(), "Plugin settings");
            return;
        }
        if (descriptor.getSettings().isEmpty()) {
            dialogs.showInfo("Plugin " + element.getPluginName() + " has no settings.", "Plugin settings");
            return;
        }
        SettingsDialog.Plugin settings = new SettingsDialog.Plugin(
                element.getPluginName(), descriptor,
                new PluginSettingsImpl(descriptor, element.getPluginSettings())
        );
        new SettingsDialog(gui, List.of(settings), () -> {
        }, dialogs).show();
    }
}
