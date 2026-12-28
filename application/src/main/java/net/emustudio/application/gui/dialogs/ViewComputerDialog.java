/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.SchemaPreviewPanel;
import net.emustudio.application.naming.PluginNames;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.ui.swing.SwingContent;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.io.IOException;
import java.net.URI;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;

/**
 * Shows plugins of the computer and its schema.
 */
public final class ViewComputerDialog {
    private static final Logger LOGGER = LoggerFactory.getLogger(ViewComputerDialog.class);
    private static final Dimension SIZE = new Dimension(800, 600);
    private static final String NOT_AVAILABLE = "Plug-in is not available. Please select another one.";

    private final VirtualComputer computer;
    private final Dialogs dialogs;
    private final Window window;

    private final ButtonGroup pluginToggles = new ButtonGroup();
    private final JLabel category = createTitle();
    private final JPanel devicePanel = new JPanel(new BorderLayout(6, 0));
    private final JComboBox<String> device;
    private final JLabel name = createTitle();
    private final JPanel metadata = new JPanel(new GridBagLayout());
    private final JLabel version = new JLabel();
    private final JLabel fileName = new JLabel();
    private final JLabel copyright = new JLabel();
    private final JPanel descriptionPanel = new JPanel();
    private final JTextArea description = DialogParts.wrappedText("");
    private final JButton documentation = new JButton("User documentation");
    private URI documentationUrl;

    /**
     * Creates the dialog. It must run in the event dispatch thread.
     *
     * @param gui         makes the window
     * @param computer    computer
     * @param appSettings application settings
     * @param dialogs     asks where to save the schema
     */
    public ViewComputerDialog(GUI gui, VirtualComputer computer, AppSettings appSettings, Dialogs dialogs) {
        this.computer = Objects.requireNonNull(computer);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.device = new JComboBox<>(PluginNames.ofDevices(computer).toArray(new String[0]));

        JLabel title = DialogParts.heading(computer.getComputerConfig().getName());
        title.setHorizontalAlignment(SwingConstants.CENTER);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Computer info", createInfoTab());
        tabs.addTab("Abstract schema", createSchemaTab(
                new SchemaPreviewPanel(new Schema(computer.getComputerConfig(), appSettings), dialogs)
        ));
        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        content.setPreferredSize(SIZE);
        content.add(title, BorderLayout.NORTH);
        content.add(tabs, BorderLayout.CENTER);

        this.window = gui.dialog("Computer information preview");
        SwingContent.add(window, content).grow();
        showCPU();
    }

    /**
     * Shows the dialog and waits until the user closes it.
     */
    public void show() {
        window.show();
    }

    private JComponent createInfoTab() {
        JToolBar toolbar = DialogParts.toolbar(SwingConstants.VERTICAL);
        toolbar.add(createToggle(
                "compiler", "Compiler information", computer.getCompiler().isPresent(), this::showCompiler
        ));
        JToggleButton cpu = createToggle("cpu", "CPU information", computer.getCPU().isPresent(), this::showCPU);
        cpu.setSelected(true);
        cpu.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && cpu.isShowing()) {
                cpu.requestFocusInWindow();
            }
        });
        toolbar.add(cpu);
        toolbar.add(createToggle(
                "memory", "Memory information", computer.getMemory().isPresent(), this::showMemory
        ));
        toolbar.add(createToggle(
                "device", "Devices information", !computer.getDevices().isEmpty(), this::showDevice
        ));

        JLabel deviceLabel = new JLabel("Select device:");
        deviceLabel.setLabelFor(device);
        device.addActionListener(e -> showDevice());
        devicePanel.add(deviceLabel, BorderLayout.LINE_START);
        devicePanel.add(device, BorderLayout.CENTER);

        addMetadata("Version", version);
        addMetadata("Plugin file", fileName);
        GridBagConstraints wide = row(6);
        wide.gridwidth = 2;
        metadata.add(copyright, wide);

        description.setFocusable(true);
        description.getAccessibleContext().setAccessibleName("Plugin description");
        documentation.addActionListener(e -> openDocumentation());
        JPanel documentationPanel = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        documentationPanel.add(documentation);
        descriptionPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder("Description"), BorderFactory.createEmptyBorder(6, 8, 8, 8)
        ));
        JScrollPane descriptionScroll = new JScrollPane(description) {
            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        descriptionScroll.setBorder(BorderFactory.createEmptyBorder());
        descriptionPanel.setLayout(new BoxLayout(descriptionPanel, BoxLayout.PAGE_AXIS));
        descriptionPanel.add(descriptionScroll);
        descriptionPanel.add(Box.createVerticalStrut(8));
        descriptionPanel.add(documentationPanel);

        JPanel info = new JPanel(new GridBagLayout());
        info.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        info.add(category, row(0));
        info.add(devicePanel, row(10));
        info.add(name, row(10));
        info.add(metadata, row(0));
        GridBagConstraints rest = row(10);
        rest.fill = GridBagConstraints.BOTH;
        rest.weighty = 1;
        info.add(descriptionPanel, rest);
        return createTab(toolbar, info);
    }

    private static JComponent createSchemaTab(SchemaPreviewPanel schema) {
        JButton save = DialogParts.iconButton("save", "Save schema image");
        save.addActionListener(e -> schema.saveSchemaImage());
        JToolBar toolbar = DialogParts.toolbar(SwingConstants.VERTICAL);
        toolbar.add(save);
        return createTab(toolbar, DialogParts.schemaView(schema));
    }

    private static JComponent createTab(JToolBar toolbar, JComponent content) {
        JPanel tab = new JPanel(new BorderLayout(8, 0));
        tab.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        tab.add(toolbar, BorderLayout.LINE_START);
        tab.add(content, BorderLayout.CENTER);
        return tab;
    }

    private JToggleButton createToggle(String icon, String text, boolean enabled, Runnable show) {
        JToggleButton toggle = DialogParts.iconToggle(icon, text);
        toggle.setEnabled(enabled);
        toggle.addActionListener(e -> show.run());
        pluginToggles.add(toggle);
        return toggle;
    }

    private static JLabel createTitle() {
        JLabel label = new JLabel();
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        return label;
    }

    private void addMetadata(String text, JLabel value) {
        GridBagConstraints left = row(6);
        left.gridwidth = 1;
        left.weightx = 0;
        left.insets.right = 12;
        metadata.add(new JLabel(text), left);
        GridBagConstraints right = row(6);
        right.gridx = 1;
        metadata.add(value, right);
    }

    private static GridBagConstraints row(int gap) {
        GridBagConstraints row = new GridBagConstraints();
        row.gridx = 0;
        row.weightx = 1;
        row.fill = GridBagConstraints.HORIZONTAL;
        row.insets = new Insets(gap, 0, 0, 0);
        return row;
    }

    private void showCompiler() {
        show("Compiler information", computer.getCompiler(), computer.getComputerConfig().getCompiler());
    }

    private void showCPU() {
        show("CPU information", computer.getCPU(), computer.getComputerConfig().getCPU());
    }

    private void showMemory() {
        show("Memory information", computer.getMemory(), computer.getComputerConfig().getMemory());
    }

    private void showDevice() {
        int index = device.getSelectedIndex();
        show(
                "Device information", Optional.of(computer.getDevices().get(index)),
                Optional.of(computer.getComputerConfig().getDevices().get(index))
        );
        devicePanel.setVisible(true);
    }

    private void show(String title, Optional<? extends Plugin> plugin, Optional<PluginConfig> config) {
        category.setText(title);
        devicePanel.setVisible(false);
        Optional<PluginDescriptor> found = plugin.map(Plugin::getDescriptor);
        metadata.setVisible(found.isPresent());
        descriptionPanel.setVisible(found.isPresent());
        name.setText(found.map(PluginDescriptor::getTitle).orElse(NOT_AVAILABLE));
        found.ifPresent(descriptor -> {
            version.setText(descriptor.getVersion());
            fileName.setText(config.map(PluginConfig::getPluginFile).orElse(""));
            copyright.setText(descriptor.getCopyright().orElse(""));
            description.setText(descriptor.getDescription().orElse(""));
            description.setCaretPosition(0);
            documentationUrl = descriptor.getDocumentationUrl().orElse(null);
            documentation.setVisible(documentationUrl != null);
            documentation.setToolTipText(documentationUrl == null ? null : documentationUrl.toString());
        });
    }

    private void openDocumentation() {
        URI url = documentationUrl;
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws IOException {
                Desktop.getDesktop().browse(url);
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                } catch (ExecutionException e) {
                    LOGGER.warn("Could not open {}", url, e.getCause());
                    dialogs.showInfo("Open this address in a web browser:\n" + url, "User documentation");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }
}
