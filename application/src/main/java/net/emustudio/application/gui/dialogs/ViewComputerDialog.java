/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.ToolbarButton;
import net.emustudio.application.gui.ToolbarToggleButton;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.SchemaPreviewPanel;
import net.emustudio.application.naming.PluginNames;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.ui.ExtendedDialogs;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.Plugin;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.Objects;
import java.util.Optional;

public class ViewComputerDialog extends JDialog {
    private final VirtualComputer computer;

    private final ButtonGroup pluginButtons = new ButtonGroup();
    private final JPanel panelSelectDevice = new JPanel(new BorderLayout(6, 0));
    private final JComboBox<String> cmbDevice = new JComboBox<>();
    private final JLabel lblName = new JLabel(" ");
    private final JLabel lblFileName = new JLabel(" ");
    private final JLabel lblVersion = new JLabel(" ");
    private final JLabel lblCopyright = new JLabel(" ");
    private final JTextArea txtDescription = new JTextArea(5, 20);

    public ViewComputerDialog(JFrame parent, VirtualComputer computer, AppSettings appSettings,
                              ExtendedDialogs dialogs) {
        super(parent, "Computer information preview", true);
        this.computer = Objects.requireNonNull(computer);

        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        getRootPane().registerKeyboardAction(
                e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW
        );

        JLabel lblComputerName = new JLabel(computer.getComputerConfig().getName(), SwingConstants.CENTER);
        lblComputerName.setFont(
                lblComputerName.getFont().deriveFont(Font.BOLD, lblComputerName.getFont().getSize2D() + 3)
        );
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Computer info", createInfoPanel());
        tabs.addTab("Abstract schema", createSchemaPanel(new SchemaPreviewPanel(
                new Schema(computer.getComputerConfig(), appSettings), dialogs
        )));

        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(8, 12, 12, 12));
        content.add(lblComputerName, BorderLayout.NORTH);
        content.add(tabs, BorderLayout.CENTER);
        setContentPane(content);
        pack();
        setLocationRelativeTo(parent);

        showCPU();
    }

    private JPanel createInfoPanel() {
        JToolBar toolbar = createToolbar();
        toolbar.add(createPluginButton(
                "compile.png", "Compiler information", computer.getCompiler().isPresent(), this::showCompiler
        ));
        JToggleButton btnCPU = createPluginButton("cpu.gif", "CPU information", true, this::showCPU);
        btnCPU.setSelected(true);
        toolbar.add(btnCPU);
        toolbar.add(createPluginButton(
                "ram.gif", "Memory information", computer.getMemory().isPresent(), this::showMemory
        ));
        toolbar.add(createPluginButton(
                "device.png", "Devices information", !computer.getDevices().isEmpty(), this::showDevice
        ));

        PluginNames.ofDevices(computer).forEach(cmbDevice::addItem);
        cmbDevice.addActionListener(e -> showDevice());
        panelSelectDevice.setBorder(BorderFactory.createEmptyBorder(0, 0, 12, 0));
        panelSelectDevice.add(new JLabel("Select device:"), BorderLayout.WEST);
        panelSelectDevice.add(cmbDevice, BorderLayout.CENTER);

        lblName.setFont(lblName.getFont().deriveFont(Font.BOLD));
        JPanel details = new JPanel(new GridLayout(0, 1, 0, 6));
        details.add(lblName);
        details.add(lblFileName);
        details.add(lblVersion);
        details.add(lblCopyright);

        txtDescription.setEditable(false);
        txtDescription.setLineWrap(true);
        txtDescription.setWrapStyleWord(true);

        JPanel header = new JPanel(new BorderLayout());
        header.add(panelSelectDevice, BorderLayout.NORTH);
        header.add(details, BorderLayout.CENTER);
        JPanel plugin = new JPanel(new BorderLayout(0, 12));
        plugin.add(header, BorderLayout.NORTH);
        plugin.add(new JScrollPane(txtDescription), BorderLayout.CENTER);
        return createTab(toolbar, plugin);
    }

    private static JPanel createSchemaPanel(SchemaPreviewPanel schema) {
        JToolBar toolbar = createToolbar();
        toolbar.add(new ToolbarButton(schema::saveSchemaImage, "dialogs/document-save.png", "Save schema image"));

        JScrollPane scroll = new JScrollPane(schema);
        scroll.getHorizontalScrollBar().setUnitIncrement(10);
        scroll.getVerticalScrollBar().setUnitIncrement(10);
        return createTab(toolbar, scroll);
    }

    private static JToolBar createToolbar() {
        JToolBar toolbar = new JToolBar(SwingConstants.VERTICAL);
        toolbar.setFloatable(false);
        toolbar.setRollover(true);
        return toolbar;
    }

    private static JPanel createTab(JToolBar toolbar, JComponent content) {
        JPanel tab = new JPanel(new BorderLayout(8, 0));
        tab.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        tab.setPreferredSize(new Dimension(580, 305));
        tab.add(toolbar, BorderLayout.WEST);
        tab.add(content, BorderLayout.CENTER);
        return tab;
    }

    private JToggleButton createPluginButton(String icon, String tooltip, boolean enabled, Runnable show) {
        JToggleButton button = new ToolbarToggleButton(show, "dialogs/" + icon, tooltip);
        button.setEnabled(enabled);
        pluginButtons.add(button);
        return button;
    }

    private void showCompiler() {
        show(computer.getCompiler(), computer.getComputerConfig().getCompiler());
    }

    private void showCPU() {
        show(computer.getCPU(), computer.getComputerConfig().getCPU());
    }

    private void showMemory() {
        show(computer.getMemory(), computer.getComputerConfig().getMemory());
    }

    private void showDevice() {
        int index = cmbDevice.getSelectedIndex();
        if (index >= 0) {
            show(
                    Optional.of(computer.getDevices().get(index)),
                    Optional.of(computer.getComputerConfig().getDevices().get(index))
            );
            panelSelectDevice.setVisible(true);
        }
    }

    private void show(Optional<? extends Plugin> plugin, Optional<PluginConfig> config) {
        panelSelectDevice.setVisible(false);
        plugin.map(Plugin::getDescriptor).ifPresent(descriptor -> {
            lblName.setText(descriptor.getTitle());
            lblVersion.setText(descriptor.getVersion());
            lblFileName.setText(config.map(PluginConfig::getPluginFile).orElse(""));
            lblCopyright.setText(descriptor.getCopyright().orElse(""));
            txtDescription.setText(descriptor.getDescription().orElse(""));
            txtDescription.setCaretPosition(0);
        });
    }
}
