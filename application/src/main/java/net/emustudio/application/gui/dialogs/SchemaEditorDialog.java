/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.GuiAction;
import net.emustudio.application.gui.ToolbarButton;
import net.emustudio.application.gui.ToolbarToggleButton;
import net.emustudio.application.gui.schema.DrawingPanel;
import net.emustudio.application.gui.schema.DrawingPanel.Tool;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.elements.Element;
import net.emustudio.application.gui.settings.SettingsDialog;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.ui.ExtendedDialogs;
import net.emustudio.application.virtualcomputer.PluginCatalog;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ItemEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

public class SchemaEditorDialog extends JDialog {
    private final static Logger LOGGER = LoggerFactory.getLogger(SchemaEditorDialog.class);
    private final static PluginComboModel EMPTY_MODEL = new PluginComboModel(Collections.emptyList(), false);

    private final Schema schema;
    private final ExtendedDialogs dialogs;

    private final DrawingPanel panel;
    private final ButtonGroup groupDraw = new ButtonGroup();
    private final JComboBox<PluginCatalog.Entry> cmbPlugin = new JComboBox<>(EMPTY_MODEL);
    private final JSlider sliderGridGap = new JSlider(JSlider.VERTICAL, 5, 100, 30);
    private final ToolbarToggleButton btnBidirection = new ToolbarToggleButton(
            this::changeLineDirection, "dialogs/bidirection.gif", "Bidirectional connection"
    );
    private final ToolbarToggleButton btnUseGrid = new ToolbarToggleButton(
            this::changeGrid, "dialogs/grid_memory.gif", "Set/unset using grid"
    );
    private boolean buttonSelected; // a button of groupDraw, before the click which is being handled
    private Tool pluginTool = Tool.TOOL_NOTHING;

    public SchemaEditorDialog(JDialog parent, Schema schema, ExtendedDialogs dialogs) {
        super(parent, "Computer editor [" + schema.getComputerConfig().getName() + "]", true);

        this.schema = Objects.requireNonNull(schema);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.panel = new DrawingPanel(schema);

        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        initComponents();
        pack();
        setLocationRelativeTo(parent);
    }

    private void initComponents() {
        panel.addMouseListener(panel);
        panel.addMouseMotionListener(panel);
        panel.addToolListener(this::unsetTool);
        panel.addElementOpenListener(this::openPluginSettings);
        panel.addLineOpenListener(line -> new ConnectionDialog(
                this, line, schema.getDescriptor(line.getFrom()), schema.getDescriptor(line.getTo()), panel::repaint
        ).setVisible(true));
        bindKey(KeyEvent.VK_ESCAPE, () -> {
            panel.cancelDrawing();
            schema.select(-1, -1, 0, 0);
        });
        bindKey(KeyEvent.VK_DELETE, () -> {
            panel.cancelDrawing();
            schema.deleteSelected();
            panel.repaint();
        });

        JScrollPane scrollScheme = new JScrollPane(panel);
        scrollScheme.getHorizontalScrollBar().setUnitIncrement(10);
        scrollScheme.getVerticalScrollBar().setUnitIncrement(10);
        scrollScheme.setPreferredSize(new Dimension(616, 341));

        sliderGridGap.setPaintTicks(true);
        sliderGridGap.setSnapToTicks(true);
        sliderGridGap.setToolTipText("Set grid size");
        sliderGridGap.addChangeListener(e -> {
            panel.setGridGap(sliderGridGap.getValue());
            schema.setSchemaGridGap(sliderGridGap.getValue());
        });
        sliderGridGap.setValue(schema.getSchemaGridGap());

        JPanel content = new JPanel(new BorderLayout(6, 6));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(createToolbar(), BorderLayout.NORTH);
        content.add(scrollScheme, BorderLayout.CENTER);
        content.add(sliderGridGap, BorderLayout.EAST);
        setContentPane(content);
    }

    private JToolBar createToolbar() {
        btnBidirection.setSelected(true);
        btnUseGrid.setSelected(schema.useSchemaGrid());

        JButton btnPluginSettings = new JButton(new GuiAction("Plugin settings...", this::openSelectedPluginSettings)
                .tooltip("Settings of the selected plugin"));
        btnPluginSettings.setFocusable(false);

        cmbPlugin.setToolTipText("Select plug-in");
        cmbPlugin.setRenderer(PluginComboModel.renderer());
        cmbPlugin.setPreferredSize(new Dimension(200, cmbPlugin.getPreferredSize().height));
        cmbPlugin.addActionListener(e -> ((PluginComboModel) cmbPlugin.getModel()).getSelectedEntry().ifPresentOrElse(
                entry -> panel.setTool(pluginTool, entry.getFileName(), entry.getDescriptor().orElseThrow()),
                panel::cancelDrawing
        ));

        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.setRollover(true);
        toolbar.add(new ToolbarButton(this::save, "dialogs/document-save.png", "Save & Close"));
        toolbar.addSeparator();
        toolbar.add(createPluginButton(
                PluginDescriptor.Type.COMPILER, Tool.TOOL_COMPILER, "compile.png", "Set compiler"
        ));
        toolbar.add(createPluginButton(PluginDescriptor.Type.CPU, Tool.TOOL_CPU, "cpu.gif", "Set CPU"));
        toolbar.add(createPluginButton(
                PluginDescriptor.Type.MEMORY, Tool.TOOL_MEMORY, "ram.gif", "Set operating memory"
        ));
        toolbar.add(createPluginButton(PluginDescriptor.Type.DEVICE, Tool.TOOL_DEVICE, "device.png", "Add device"));
        toolbar.addSeparator();
        toolbar.add(createToolButton(
                () -> panel.setTool(Tool.TOOL_CONNECTION), "connection.png", "Add connection"
        ));
        toolbar.add(btnBidirection);
        toolbar.addSeparator();
        toolbar.add(createToolButton(
                () -> panel.setTool(Tool.TOOL_DELETE), "edit-delete.png", "Delete component or connection"
        ));
        toolbar.addSeparator();
        toolbar.add(btnPluginSettings);
        toolbar.addSeparator();
        toolbar.add(cmbPlugin);
        toolbar.addSeparator();
        toolbar.add(btnUseGrid);
        return toolbar;
    }

    private ToolbarToggleButton createPluginButton(PluginDescriptor.Type type, Tool tool, String icon,
                                                   String tooltip) {
        return createToolButton(() -> {
            pluginTool = tool;
            showPlugins(type);
        }, icon, tooltip);
    }

    /**
     * Creates a button which starts using a tool; another click stops it.
     */
    private ToolbarToggleButton createToolButton(Runnable useTool, String icon, String tooltip) {
        ToolbarToggleButton button = new ToolbarToggleButton(() -> {
            boolean wasSelected = buttonSelected;
            panel.setTool(Tool.TOOL_NOTHING);
            cmbPlugin.setModel(EMPTY_MODEL);
            if (wasSelected) {
                unsetTool();
            } else {
                buttonSelected = true;
                useTool.run();
            }
        }, "dialogs/" + icon, tooltip);
        button.addItemListener(e -> {
            if (e.getStateChange() == ItemEvent.DESELECTED) {
                buttonSelected = false;
            }
        });
        groupDraw.add(button);
        return button;
    }

    private void unsetTool() {
        panel.setTool(Tool.TOOL_NOTHING);
        cmbPlugin.setModel(EMPTY_MODEL);
        groupDraw.clearSelection();
        buttonSelected = false;
    }

    private void bindKey(int keyCode, Runnable action) {
        getRootPane().registerKeyboardAction(
                e -> action.run(), KeyStroke.getKeyStroke(keyCode, 0), JComponent.WHEN_IN_FOCUSED_WINDOW
        );
    }

    private void changeLineDirection() {
        panel.setFutureLineDirection(btnBidirection.isSelected());
    }

    private void changeGrid() {
        panel.setUsingGrid(btnUseGrid.isSelected());
        sliderGridGap.setEnabled(btnUseGrid.isSelected());
        schema.setSchemaGridGap(sliderGridGap.getValue());
    }

    private void save() {
        schema.save();
        dispose();
    }

    private void showPlugins(PluginDescriptor.Type type) {
        try {
            List<PluginCatalog.Entry> plugins = PluginCatalog.list(ConfigFiles.getPluginDirectory(type), type);
            cmbPlugin.setModel(new PluginComboModel(plugins, type == PluginDescriptor.Type.DEVICE));
            selectFirstPlugin();
        } catch (IOException e) {
            LOGGER.error("Could not list {} plugins", type, e);
        }
    }

    private void selectFirstPlugin() {
        for (int i = 0; i < cmbPlugin.getItemCount(); i++) {
            if (!cmbPlugin.getItemAt(i).isBroken()) {
                cmbPlugin.setSelectedIndex(i);
                return;
            }
        }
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
        SettingsDialog.Plugin plugin = new SettingsDialog.Plugin(
                element.getPluginName(), descriptor,
                new PluginSettingsImpl(descriptor, element.getPluginSettings())
        );
        new SettingsDialog(this, List.of(plugin), () -> {
        }, dialogs).setVisible(true);
    }
}
