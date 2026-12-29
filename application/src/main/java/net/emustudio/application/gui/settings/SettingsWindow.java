/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.settings;

import net.emustudio.application.naming.PluginNames;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Settings of plugins like {@link SettingsDialog}, but made only from widgets, so a terminal can show them. Options of
 * plugin windows are missing, because a terminal ignores them. Everything runs in the UI thread.
 */
public final class SettingsWindow {
    private static final Logger LOGGER = LoggerFactory.getLogger(SettingsWindow.class);
    private static final String TITLE = "Settings";
    private static final double SPLIT_RATIO = 0.25;

    private final Runnable save;
    private final Dialogs dialogs;
    private final Window window;
    private final List<Plugin> plugins = new ArrayList<>();
    private final ListBox<Plugin> list;
    private final Label message;
    private final Label errors;
    private final Button saveButton;

    private SettingsWindow(GUI gui, VirtualComputer computer, List<VirtualComputer.ComputerPlugin> declaring,
                           Dialogs dialogs) {
        ComputerConfig config = computer.getComputerConfig();
        this.save = config::save;
        this.dialogs = Objects.requireNonNull(dialogs);

        this.window = gui.dialog(TITLE);
        window.textField("Search").tooltip("Shows only settings with all these words").onChange(this::search);
        Split split = window.splitRow().ratio(SPLIT_RATIO).grow();
        this.list = split.first().listBox(List.<Plugin>of()).grow();
        Panel stack = split.second().stack().grow();
        this.message = stack.label("No settings match the search.").style(Style.MUTED);

        Map<Long, String> names = PluginNames.of(computer);
        for (VirtualComputer.ComputerPlugin plugin : declaring) {
            PluginDescriptor descriptor = plugin.getDescriptor();
            Panel panel = stack.scroll().grow();
            SettingsPage page = new SettingsPage(
                    panel, descriptor,
                    new PluginSettingsImpl(descriptor, plugin.getConfig().getPluginSettings(), config, () -> {
                    }),
                    Optional.empty(), gui, dialogs
            );
            page.addValidityListener(this::updateValidity);
            plugins.add(new Plugin(names.get(plugin.getId()), descriptor.getTitle(), page, panel));
        }
        list.onSelect(this::showPage);

        this.errors = window.label("").style(Style.ERROR);
        window.label("Most changes take effect when the computer is opened next time.").style(Style.MUTED);
        Panel buttons = window.row();
        buttons.label("").grow();
        this.saveButton = buttons.button("Save", this::saveAndClose).primary();
        buttons.button("Cancel", window::close);

        search("");
        updateValidity();
    }

    /**
     * Shows the settings and waits until the user closes them. If no plugin has settings, tells it to the user.
     *
     * @param gui      makes the window
     * @param computer computer whose plugins are set
     * @param dialogs  shows errors and asks for files
     */
    public static void show(GUI gui, VirtualComputer computer, Dialogs dialogs) {
        List<VirtualComputer.ComputerPlugin> declaring = computer.getPlugins().stream()
                .filter(plugin -> !plugin.getDescriptor().getSettings().isEmpty())
                .collect(Collectors.toList());
        if (declaring.isEmpty()) {
            dialogs.showInfo("No plugin of this computer has settings.", TITLE);
        } else {
            new SettingsWindow(gui, computer, declaring, dialogs).window.show();
        }
    }

    private void search(String text) {
        List<String> words = List.of(text.strip().toLowerCase(Locale.ROOT).split("\\s+"));
        Optional<Plugin> selected = list.getSelected();
        List<Plugin> found = plugins.stream()
                .filter(plugin -> plugin.page.search(plugin.name + " " + plugin.title, words))
                .collect(Collectors.toList());
        list.items(found);
        Plugin shown = selected.filter(found::contains).orElse(found.isEmpty() ? null : found.get(0));
        if (shown != null) {
            list.select(shown);
        }
        showPage(shown);
    }

    /**
     * @param shown null if no page is shown
     */
    private void showPage(Plugin shown) {
        message.visible(shown == null);
        plugins.forEach(plugin -> plugin.panel.visible(plugin == shown));
    }

    private void updateValidity() {
        String invalid = plugins.stream()
                .filter(plugin -> plugin.page.hasErrors())
                .map(Plugin::toString)
                .collect(Collectors.joining(", "));
        errors.text(invalid.isEmpty() ? "" : "Correct the invalid values of: " + invalid)
                .visible(!invalid.isEmpty());
        saveButton.enabled(invalid.isEmpty());
    }

    private void saveAndClose() {
        try {
            plugins.forEach(plugin -> plugin.page.save());
            save.run();
            window.close();
        } catch (RuntimeException e) {
            LOGGER.error("Could not save settings", e);
            dialogs.showError("Could not save settings: " + e.getMessage(), TITLE);
        }
    }

    private static final class Plugin {
        private final String name;
        private final String title;
        private final SettingsPage page;
        private final Panel panel;

        private Plugin(String name, String title, SettingsPage page, Panel panel) {
            this.name = name;
            this.title = title;
            this.page = page;
            this.panel = panel;
        }

        @Override
        public String toString() {
            return name;
        }
    }
}
