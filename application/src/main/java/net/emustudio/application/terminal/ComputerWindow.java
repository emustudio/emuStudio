/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.terminal;

import net.emustudio.application.naming.PluginNames;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Window;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Tells about plugins of the computer.
 */
final class ComputerWindow {
    private static final double SPLIT_RATIO = 0.35;
    private static final int LINE_LENGTH = 50;

    private ComputerWindow() {
    }

    static void show(GUI gui, VirtualComputer computer) {
        Window window = gui.dialog("Computer \"" + computer.getComputerConfig().getName() + "\"");
        Split split = window.splitRow().ratio(SPLIT_RATIO).grow();
        Map<Long, String> names = PluginNames.of(computer);
        List<VirtualComputer.ComputerPlugin> plugins = computer.getPlugins();
        ListBox<VirtualComputer.ComputerPlugin> list = split.first()
                .listBox(plugins)
                .format(plugin -> names.get(plugin.getId()))
                .grow();
        Panel details = split.second().column().grow();
        Label title = details.label("").wrap(LINE_LENGTH).style(Style.BOLD);
        Label facts = details.label("").wrap(LINE_LENGTH);
        Label description = details.label("").wrap(LINE_LENGTH);
        Consumer<VirtualComputer.ComputerPlugin> show = plugin -> {
            PluginDescriptor descriptor = plugin.getDescriptor();
            title.text(descriptor.getTitle());
            facts.text("Version: " + descriptor.getVersion()
                    + "\nPlugin file: " + plugin.getConfig().getPluginFile()
                    + descriptor.getCopyright().map(copyright -> "\n" + copyright).orElse("")
                    + descriptor.getDocumentationUrl().map(url -> "\nDocumentation: " + url).orElse(""));
            description.text(descriptor.getDescription().orElse(""));
        };
        list.onSelect(show);
        plugins.stream().findFirst().ifPresent(plugin -> {
            list.select(plugin);
            show.accept(plugin);
        });
        Panel buttons = window.row();
        buttons.label("").grow();
        buttons.button("Close", window::close).primary();
        window.show();
    }
}
