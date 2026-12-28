/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.settings;

import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Settings of plugins, with one page for each plugin. The pages are made from the settings declared in plugin
 * descriptors.
 */
public final class SettingsDialog {
    private static final Logger LOGGER = LoggerFactory.getLogger(SettingsDialog.class);

    private final List<Plugin> plugins;
    private final List<SettingsPage> pages = new ArrayList<>();
    private final List<Panel> panels = new ArrayList<>();
    private final Runnable save;
    private final Dialogs dialogs;
    private final Window window;
    private final ListBox<Plugin> pluginList;
    private final Button saveButton;

    /**
     * Settings of one plugin to show.
     */
    public static final class Plugin {
        private final String title;
        private final PluginDescriptor descriptor;
        private final PluginSettings settings;

        /**
         * @param title      name of the page
         * @param descriptor descriptor which declares the settings
         * @param settings   settings to edit
         */
        public Plugin(String title, PluginDescriptor descriptor, PluginSettings settings) {
            this.title = Objects.requireNonNull(title);
            this.descriptor = Objects.requireNonNull(descriptor);
            this.settings = Objects.requireNonNull(settings);
        }

        @Override
        public String toString() {
            return title;
        }
    }

    /**
     * @param gui     makes the window
     * @param plugins plugins whose settings are edited; at least one
     * @param save    called after the values are written, to save them
     * @param dialogs shows errors and asks for files
     */
    public SettingsDialog(GUI gui, List<Plugin> plugins, Runnable save, Dialogs dialogs) {
        if (plugins.isEmpty()) {
            throw new IllegalArgumentException("There are no plugins to set");
        }
        this.plugins = List.copyOf(plugins);
        this.save = Objects.requireNonNull(save);
        this.dialogs = Objects.requireNonNull(dialogs);

        this.window = gui.dialog(plugins.size() == 1 ? "Settings of " + plugins.get(0).title : "Settings");
        Panel content = window.row().grow();
        this.pluginList = content.listBox(this.plugins)
                .itemStyle(plugin -> hasErrors(plugin) ? Set.of(Style.ERROR) : Set.of())
                .itemTooltip(plugin -> hasErrors(plugin) ? "Some values are invalid" : "")
                .onSelect(this::showPage)
                .visible(plugins.size() > 1);
        Panel stack = content.stack().grow();
        for (Plugin plugin : plugins) {
            Panel panel = stack.scroll().grow();
            SettingsPage page = new SettingsPage(panel, plugin.descriptor, plugin.settings, gui, dialogs);
            page.addValidityListener(this::updateValidity);
            pages.add(page);
            panels.add(panel);
        }

        window.label("Changes take effect when the computer is opened next time.").style(Style.MUTED);
        Panel buttons = window.row();
        buttons.label("").grow();
        this.saveButton = buttons.button("Save", this::saveAndClose).primary();
        buttons.button("Cancel", window::close);

        pluginList.select(plugins.get(0));
        showPage(plugins.get(0));
        updateValidity();
    }

    /**
     * Shows the dialog and waits until the user closes it.
     */
    public void show() {
        window.show();
    }

    private boolean hasErrors(Plugin plugin) {
        int index = plugins.indexOf(plugin);
        return index < pages.size() && pages.get(index).hasErrors();
    }

    private void showPage(Plugin plugin) {
        for (int i = 0; i < panels.size(); i++) {
            panels.get(i).visible(plugins.get(i) == plugin);
        }
    }

    private void updateValidity() {
        boolean valid = pages.stream().noneMatch(SettingsPage::hasErrors);
        saveButton.enabled(valid).tooltip(valid ? "" : "Correct the invalid values first");
        pluginList.items(plugins); // shows the current styles
    }

    private void saveAndClose() {
        try {
            pages.forEach(SettingsPage::save);
            save.run();
            window.close();
        } catch (RuntimeException e) {
            LOGGER.error("Could not save settings", e);
            dialogs.showError("Could not save settings: " + e.getMessage(), "Settings");
        }
    }
}
