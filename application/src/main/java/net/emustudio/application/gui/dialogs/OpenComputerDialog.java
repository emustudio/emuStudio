/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.SchemaEditorDialog;
import net.emustudio.application.gui.schema.SchemaPreviewPanel;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.virtualcomputer.PluginCatalog;
import net.emustudio.emulib.Unchecked;
import net.emustudio.emulib.application.settings.CannotUpdateSettingException;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.ui.components.DialogBase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.event.ListSelectionEvent;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

import static net.emustudio.application.Resources.getVersion;
import static net.emustudio.application.settings.ConfigFiles.createConfiguration;
import static net.emustudio.application.settings.ConfigFiles.getAbsolutePluginPath;
import static net.emustudio.application.settings.ConfigFiles.loadConfiguration;
import static net.emustudio.application.settings.ConfigFiles.loadConfigurations;
import static net.emustudio.application.settings.ConfigFiles.removeConfiguration;
import static net.emustudio.application.settings.ConfigFiles.renameConfiguration;

public class OpenComputerDialog extends DialogBase {
    private final static Logger LOGGER = LoggerFactory.getLogger(OpenComputerDialog.class);
    private static final double SCHEMA_RESIZE_WEIGHT = 0.60;
    private static final int PREFERRED_SCHEMA_HEIGHT = 480;
    private static final int MAX_CONFIGURATION_KEY_WIDTH = 180;

    private final ConfigurationsListModel configurationsModel;
    private final SchemaPreviewPanel preview;
    private final AppSettings appSettings;
    private final Dialogs dialogs;
    private final Consumer<ComputerConfig> selectComputer;
    private final EmuStudioGui gui;

    private final JList<ComputerConfig> lstConfig = new JList<>();
    private JPanel configurationPanel;

    public OpenComputerDialog(AppSettings appSettings, Dialogs dialogs, Consumer<ComputerConfig> selectComputer,
                              EmuStudioGui gui, List<ComputerConfig> configurations) {
        super((java.awt.Frame) null, "emuStudio - Open virtual computer", true);
        this.configurationsModel = new ConfigurationsListModel(configurations);
        this.appSettings = Objects.requireNonNull(appSettings);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.selectComputer = Objects.requireNonNull(selectComputer);
        this.gui = Objects.requireNonNull(gui);
        gui.setWindowIcon(this);
        this.preview = new SchemaPreviewPanel(null, dialogs);

        lstConfig.setModel(configurationsModel);
        lstConfig.getAccessibleContext().setAccessibleName("Virtual computers");

        buildContent();
        setMinimumSize(new Dimension(700, 500));
        setSize(900, 650);
    }

    void update() {
        configurationsModel.update();
        lstConfig.clearSelection();
        lstConfigValueChanged(null);
    }

    @Override
    protected JComponent initializeComponents() {
        JSplitPane splitConfig = gui.splitPane(JSplitPane.HORIZONTAL_SPLIT, null, null, 0);
        JToolBar toolConfig = gui.toolBar();
        toolConfig.setOrientation(SwingConstants.VERTICAL);
        JButton btnAdd = toolbarButton("Create new computer...", "add.png", e -> addComputer());
        JButton btnDelete = toolbarButton("Delete computer", "remove.png", e -> deleteComputer());
        JButton btnEdit = toolbarButton("Edit computer...", "computer.png", e -> editComputer());
        JButton btnRename = toolbarButton("Rename computer...", "rename.png", e -> renameComputer());
        JButton btnSaveSchemaImage = toolbarButton("Save schema image...", "save.png", e -> preview.saveSchemaImage());
        JScrollPane scrollPreview = gui.scrollPane(preview);
        configurationPanel = gui.panel("insets 10, fillx, wrap 1, hidemode 3", "[grow]", "");
        JScrollPane scrollConfiguration = gui.scrollPane(configurationPanel);
        scrollPreview.setMinimumSize(new Dimension(0, 100));
        scrollConfiguration.setMinimumSize(new Dimension(0, 100));
        JSplitPane splitPreview = gui.splitPane(JSplitPane.VERTICAL_SPLIT, scrollPreview, scrollConfiguration, SCHEMA_RESIZE_WEIGHT);
        JLabel lblLogo = gui.createLogoJLabel();

        lstConfig.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent evt) {
                lstConfigMouseClicked(evt);
            }
        });
        lstConfig.addListSelectionListener(this::lstConfigValueChanged);

        JScrollPane configScrollPane = gui.scrollPane(lstConfig);
        configScrollPane.setBorder(BorderFactory.createTitledBorder("Virtual computers"));
        lstConfig.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));

        toolConfig.add(btnAdd);
        toolConfig.add(btnDelete);
        toolConfig.add(btnEdit);
        toolConfig.add(btnRename);
        toolConfig.add(btnSaveSchemaImage);
        for (Component component : toolConfig.getComponents()) {
            if (component instanceof AbstractButton) component.setFocusable(true);
        }

        JPanel panelConfig = gui.panel("insets 0, fill", "[][grow]", "[grow]");
        panelConfig.add(toolConfig, "growy");
        panelConfig.add(configScrollPane, "grow");

        splitConfig.setLeftComponent(panelConfig);
        splitConfig.setRightComponent(splitPreview);

        JPanel headerPanel = createHeader(lblLogo);

        JButton btnOpen = gui.button("Open");
        // Pick the text color against each button state's fill to maintain 4.5:1 contrast.
        btnOpen.putClientProperty("FlatLaf.style", String.join("; ",
                "default.foreground: contrast($Button.default.background, #000, #fff, 18%)",
                "default.hoverForeground: contrast($Button.default.hoverBackground, #000, #fff, 18%)",
                "default.pressedForeground: contrast($Button.default.pressedBackground, #000, #fff, 18%)"));
        btnOpen.addActionListener(e -> openComputer());
        getRootPane().setDefaultButton(btnOpen);

        JButton btnClose = gui.button("Exit");
        btnClose.addActionListener(this::btnCloseActionPerformed);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent event) {
                int listWidthLimit = (int) ((splitConfig.getWidth() - splitConfig.getDividerSize()) * 0.4);
                splitConfig.setDividerLocation(Math.min(panelConfig.getPreferredSize().width, listWidthLimit));

                int previewHeight = splitPreview.getHeight() - splitPreview.getDividerSize();
                double schemaHeight = Math.max(PREFERRED_SCHEMA_HEIGHT, previewHeight * SCHEMA_RESIZE_WEIGHT);
                splitPreview.setDividerLocation((int) Math.round(Math.min(previewHeight * 0.75, schemaHeight)));
            }
        });

        // Center Panel: Header + SplitPane
        JPanel centerPanel = gui.panel("insets 0, fill", "[grow]", "[]0[grow]");
        centerPanel.add(headerPanel, "growx, wrap");
        centerPanel.add(splitConfig, "grow");

        // Buttons Panel: Bottom Right
        JPanel buttonsPanel = gui.panel("insets 5 10 10 10, fillx", "[grow][][]", "[]");
        buttonsPanel.add(btnOpen, "align right, skip 1, split 2, tag ok");
        buttonsPanel.add(btnClose, "tag cancel");

        // Root Container to hold both centers
        JPanel root = gui.panel("fill, insets 0", "[grow]", "[grow]0[]");

        root.add(centerPanel, "grow, push, wrap");
        root.add(buttonsPanel, "growx");
        return root;
    }

    private JPanel createHeader(JLabel lblLogo) {
        JLabel lblIntroduction = gui.labelTitle("Open virtual computer");
        JLabel lblPlease = gui.label("Select a virtual computer to inspect its components or open it.");
        JPanel textPanel = gui.panel("insets 0, flowy, fillx", "[grow]", "[][][]");
        textPanel.add(lblIntroduction);
        textPanel.add(lblPlease);
        textPanel.add(gui.label("emuStudio " + getVersion()));

        Icon logo = lblLogo.getIcon();
        lblLogo.setIcon(new Icon() {
            public int getIconWidth() { return 56; }
            public int getIconHeight() { return 56; }
            public void paintIcon(Component component, Graphics graphics, int x, int y) {
                Graphics2D scaled = (Graphics2D) graphics.create();
                try {
                    scaled.translate(x, y);
                    scaled.scale(56.0 / logo.getIconWidth(), 56.0 / logo.getIconHeight());
                    logo.paintIcon(component, scaled, 0, 0);
                } finally { scaled.dispose(); }
            }
        });
        JPanel headerPanel = gui.panel("insets dialog", "[]12[grow]", "[]");
        headerPanel.add(lblLogo);
        headerPanel.add(textPanel, "grow");
        return headerPanel;
    }

    private JButton toolbarButton(String name, String icon, Consumer<ActionEvent> perform) {
        return gui.toolbarButton(EmuStudioGui.action(name, "/net/emustudio/application/gui/icons/" + icon, name, perform));
    }

    private void addComputer() {
        dialogs.readString("Enter computer name:", "Create new computer", null).ifPresent(name -> {
            if (name.trim().isEmpty()) {
                dialogs.showError("Computer name must be non-empty", "Create new computer");
                return;
            }
            try {
                loadConfiguration(name).ifPresentOrElse(
                        c -> dialogs.showError("Computer '" + name + "' already exists, choose another name.", "Error"),
                        () -> {
                            ComputerConfig newComputer = Unchecked.call(() -> createConfiguration(name));
                            new SchemaEditorDialog(this, new Schema(newComputer, appSettings), dialogs, gui).setVisible(true);
                            update();
                        });
            } catch (IOException ex) {
                LOGGER.error("Could not load computer with name '{}'", name, ex);
                dialogs.showError("Could not load computer with name '" + name + "'. Please see log file for details.", "Error");
            }
        });
    }

    private void deleteComputer() {
        withSelectedComputer("Delete computer", computer -> {
            if (dialogs.ask("Do you really want to delete selected computer?", "Delete computer") != Dialogs.Answer.YES) {
                return;
            }
            try {
                removeConfiguration(computer.getName());
                update();
            } catch (IOException ex) {
                LOGGER.error("Could not remove computer configuration", ex);
                dialogs.showError("Computer could not be deleted. Please consult log for details.", "Error");
            }
        });
    }

    private void editComputer() {
        withSelectedComputer("Edit computer", computer -> {
            new SchemaEditorDialog(this, new Schema(computer, appSettings), dialogs, gui).setVisible(true);
            update();
        });
    }

    private void renameComputer() {
        withSelectedComputer("Rename computer", computer -> dialogs
                .readString("Enter new computer name:", "Rename computer", null)
                .ifPresent(newName -> {
                    if (newName.trim().isEmpty()) {
                        dialogs.showError("Computer name must be non-empty", "Rename computer");
                        return;
                    }
                    try {
                        renameConfiguration(computer, newName);
                        update();
                    } catch (CannotUpdateSettingException | IOException ex) {
                        LOGGER.error("Could not rename computer", ex);
                        dialogs.showError("Computer could not be renamed. Please see log file for details.", "Error");
                    }
                }));
    }

    private void openComputer() {
        withSelectedComputer("Open computer", computer -> {
            selectComputer.accept(computer);
            dispose();
        });
    }

    private void withSelectedComputer(String title, Consumer<ComputerConfig> operation) {
        Optional.ofNullable(lstConfig.getSelectedValue()).ifPresentOrElse(operation,
                () -> dialogs.showError("A computer has to be selected!", title));
    }

    private void lstConfigMouseClicked(MouseEvent evt) {
        if (evt.getClickCount() == 2) {
            openComputer();
        }
    }

    private void lstConfigValueChanged(ListSelectionEvent evt) {
        configurationPanel.removeAll();
        Optional.ofNullable(lstConfig.getSelectedValue()).ifPresentOrElse(computer -> {
            Schema schema = new Schema(computer, appSettings);
            for (var element : schema.getAllElements()) {
                var type = element.getPluginType();
                var plugin = PluginCatalog.inspect(getAbsolutePluginPath(element.getPluginFileName(), type), type);
                element.setDescriptorTitle(plugin.title(), plugin.descriptor().isEmpty());
            }
            preview.setSchema(schema);
            computer.getCPU().ifPresent(plugin -> addPluginConfiguration("CPU", plugin));
            computer.getMemory().ifPresent(plugin -> addPluginConfiguration("Memory", plugin));
            computer.getCompiler().ifPresent(plugin -> addPluginConfiguration("Compiler", plugin));
            computer.getDevices().forEach(plugin ->
                    addPluginConfiguration("Device (" + plugin.getPluginName() + ")", plugin));
        }, () -> preview.setSchema(null));
        preview.repaint();
        configurationPanel.revalidate();
        configurationPanel.repaint();
    }

    private void addPluginConfiguration(String title, PluginConfig plugin) {
        DefaultTableModel model = new DefaultTableModel(new String[]{"Key", "Value"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        model.addRow(new Object[]{"name", plugin.getPluginName()});
        model.addRow(new Object[]{"path", plugin.getPluginFile()});
        plugin.getConfig().<UnmodifiableConfig>getOptional("settings")
                .ifPresent(settings -> addSettingsRows(model, "", settings));

        JTable table = new JTable(model);
        table.setName(title);
        gui.styleTable(table);
        table.setTableHeader(null);
        TableColumn keyColumn = table.getColumnModel().getColumn(0);
        keyColumn.setPreferredWidth(MAX_CONFIGURATION_KEY_WIDTH);
        keyColumn.setMaxWidth(MAX_CONFIGURATION_KEY_WIDTH);

        JLabel header = new JLabel(title);
        header.setFont(header.getFont().deriveFont(Font.BOLD));
        configurationPanel.add(header, "gaptop 5");
        configurationPanel.add(table, "growx");
    }

    private void addSettingsRows(DefaultTableModel model, String prefix, UnmodifiableConfig settings) {
        settings.entrySet().stream().sorted(java.util.Comparator.comparing(UnmodifiableConfig.Entry::getKey))
                .forEach(entry -> {
                    String key = prefix + entry.getKey();
                    Object value = entry.getValue();
                    if (value instanceof UnmodifiableConfig) {
                        addSettingsRows(model, key + ".", (UnmodifiableConfig) value);
                    } else {
                        model.addRow(new Object[]{key, String.valueOf(value)});
                    }
                });
    }

    private void btnCloseActionPerformed(ActionEvent evt) {
        dispose();
    }


    private class ConfigurationsListModel extends AbstractListModel<ComputerConfig> {
        private List<ComputerConfig> computerConfigs;

        ConfigurationsListModel(List<ComputerConfig> configurations) {
            computerConfigs = List.copyOf(configurations);
        }

        @Override
        public ComputerConfig getElementAt(int index) {
            return computerConfigs.get(index);
        }

        @Override
        public int getSize() {
            return computerConfigs.size();
        }

        void update() {
            try {
                computerConfigs = loadConfigurations();
                this.fireContentsChanged(this, -1, -1);
            } catch (IOException e) {
                LOGGER.error("Could not load computer configurations", e);
            }
        }
    }
}
