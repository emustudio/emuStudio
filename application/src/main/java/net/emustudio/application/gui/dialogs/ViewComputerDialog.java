/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.Icons;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.SchemaPreviewPanel;
import net.emustudio.application.naming.PluginNames;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.ui.swing.SwingContent;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Tabs;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Shows plugins of the computer and its schema.
 */
public final class ViewComputerDialog {
    private static final int DESCRIPTION_LENGTH = 70;

    private final VirtualComputer computer;
    private final Window window;
    private final List<Toggle> pluginToggles = new ArrayList<>();
    private final Choice<Integer> device;
    private final Label name;
    private final Label fileName;
    private final Label version;
    private final Label copyright;
    private final Label description;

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

        this.window = gui.dialog("Computer information preview");
        window.label(computer.getComputerConfig().getName()).style(Style.BOLD);
        Tabs tabs = window.tabs().grow();

        Panel info = tabs.tab("Computer info");
        Toolbar toolbar = info.toolbar();
        addPluginToggle(
                toolbar, "compile.png", "Compiler information", computer.getCompiler().isPresent(), this::showCompiler
        );
        Toggle cpu = addPluginToggle(toolbar, "cpu.gif", "CPU information", true, this::showCPU);
        addPluginToggle(toolbar, "ram.gif", "Memory information", computer.getMemory().isPresent(), this::showMemory);
        addPluginToggle(
                toolbar, "device.png", "Devices information", !computer.getDevices().isEmpty(), this::showDevice
        );
        List<String> names = PluginNames.ofDevices(computer);
        this.device = info.choice(
                "Select device:", IntStream.range(0, names.size()).boxed().collect(Collectors.toList())
        ).format(names::get).onChange(index -> showDevice());
        this.name = info.label("").style(Style.BOLD);
        this.fileName = info.label("");
        this.version = info.label("");
        this.copyright = info.label("");
        this.description = info.scroll().grow().label("").wrap(DESCRIPTION_LENGTH);

        addSchema(tabs.tab("Abstract schema"), new SchemaPreviewPanel(
                new Schema(computer.getComputerConfig(), appSettings), dialogs
        ));

        cpu.on(true);
        showCPU();
    }

    /**
     * Shows the dialog and waits until the user closes it.
     */
    public void show() {
        window.show();
    }

    private static void addSchema(Panel tab, SchemaPreviewPanel schema) {
        tab.toolbar().button("Save schema image", schema::saveSchemaImage).icon(Icons.icon("document-save.png"));
        JScrollPane scroll = new JScrollPane(schema);
        scroll.setPreferredSize(new Dimension(560, 300));
        scroll.getHorizontalScrollBar().setUnitIncrement(10);
        scroll.getVerticalScrollBar().setUnitIncrement(10);
        SwingContent.add(tab, scroll).grow();
    }

    private Toggle addPluginToggle(Toolbar toolbar, String icon, String text, boolean enabled, Runnable show) {
        Toggle toggle = toolbar.toggle(text).icon(Icons.icon(icon)).enabled(enabled);
        pluginToggles.add(toggle);
        return toggle.onChange(on -> {
            pluginToggles.forEach(other -> other.on(other == toggle)); // one is always on
            show.run();
        });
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
        device.getSelected().ifPresent(index -> {
            show(
                    Optional.of(computer.getDevices().get(index)),
                    Optional.of(computer.getComputerConfig().getDevices().get(index))
            );
            device.visible(true);
        });
    }

    private void show(Optional<? extends Plugin> plugin, Optional<PluginConfig> config) {
        device.visible(false);
        plugin.map(Plugin::getDescriptor).ifPresent(descriptor -> {
            name.text(descriptor.getTitle());
            version.text(descriptor.getVersion());
            fileName.text(config.map(PluginConfig::getPluginFile).orElse(""));
            copyright.text(descriptor.getCopyright().orElse(""));
            description.text(descriptor.getDescription().orElse(""));
        });
    }
}
