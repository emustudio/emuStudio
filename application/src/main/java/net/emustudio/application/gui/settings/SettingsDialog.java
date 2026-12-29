/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.settings;

import net.emustudio.application.settings.WindowOptions;
import net.emustudio.application.ui.swing.SwingContent;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Settings of plugins, with one page for each plugin. The pages are made from the settings declared in plugin
 * descriptors. The search shows only plugins and settings with the searched words.
 */
public final class SettingsDialog {
    private static final Logger LOGGER = LoggerFactory.getLogger(SettingsDialog.class);
    private static final String CLEAR = "emustudio.clear";
    private static final int MAX_TREE_WIDTH = 260;
    private static final int SETTINGS_GAP = 12;

    private final List<Plugin> plugins;
    private final List<SettingsPage> pages = new ArrayList<>();
    private final List<Panel> panels = new ArrayList<>();
    private final Runnable save;
    private final Dialogs dialogs;
    private final Window window;
    private final JTextField search = new JTextField();
    private final PluginTree tree = new PluginTree(this::hasErrors, this::pluginSelected);
    private final Label message;
    private final Button saveButton;
    private Plugin current;

    /**
     * Settings of one plugin to show.
     */
    public static final class Plugin {
        private final String title;
        private final PluginDescriptor descriptor;
        private final PluginSettings settings;
        private final Optional<WindowOptions> window;

        /**
         * @param title      name of the page
         * @param descriptor descriptor which declares the settings
         * @param settings   settings to edit
         * @param window     options of the plugin window to edit; empty if the plugin has no window
         */
        public Plugin(String title, PluginDescriptor descriptor, PluginSettings settings,
                      Optional<WindowOptions> window) {
            this.title = Objects.requireNonNull(title);
            this.descriptor = Objects.requireNonNull(descriptor);
            this.settings = Objects.requireNonNull(settings);
            this.window = Objects.requireNonNull(window);
        }

        PluginDescriptor.Type getType() {
            return descriptor.getType();
        }

        private String getSearchedText() {
            return String.join(" ", title, descriptor.getTitle(), PluginTree.nameOf(getType()));
        }

        @Override
        public String toString() {
            return title;
        }
    }

    /**
     * Creates the dialog. It must run in the event dispatch thread.
     *
     * @param gui     makes the window
     * @param plugins plugins whose settings are edited; at least one
     * @param save    called after the values are written, to save them
     * @param dialogs shows errors and asks for files
     */
    public SettingsDialog(GUI gui, List<Plugin> plugins, Runnable save, Dialogs dialogs) {
        if (plugins.isEmpty()) {
            throw new IllegalArgumentException("There are no plugins to set");
        }
        this.plugins = plugins.stream()
                .sorted(Comparator.comparing(Plugin::getType))
                .collect(Collectors.toUnmodifiableList());
        this.save = Objects.requireNonNull(save);
        this.dialogs = Objects.requireNonNull(dialogs);

        this.window = gui.dialog(plugins.size() == 1 ? "Settings of " + plugins.get(0).title : "Settings");
        setupSearch();
        SwingContent.add(window, search);
        Panel content = window.row().grow();
        if (plugins.size() > 1) {
            SwingContent.add(content, createTreeScroll());
        }
        Panel stack = content.stack().grow();
        this.message = stack.label("").style(Style.MUTED);
        for (Plugin plugin : this.plugins) {
            Panel panel = stack.scroll().gap(SETTINGS_GAP).grow();
            SettingsPage page = new SettingsPage(
                    panel, plugin.descriptor, plugin.settings, plugin.window, gui, dialogs
            );
            page.addValidityListener(this::updateValidity);
            pages.add(page);
            panels.add(panel);
        }

        window.label("Most changes take effect when the computer is opened next time.").style(Style.MUTED);
        Panel buttons = window.row();
        buttons.label("").grow();
        this.saveButton = buttons.button("Save", this::saveAndClose).primary();
        buttons.button("Cancel", window::close);

        this.current = this.plugins.get(0);
        search();
        updateValidity();
    }

    /**
     * Shows the dialog and waits until the user closes it.
     */
    public void show() {
        window.show();
    }

    private void setupSearch() {
        search.putClientProperty("JTextField.placeholderText", "Search settings");
        search.putClientProperty("JTextField.showClearButton", true);
        search.getAccessibleContext().setAccessibleName("Search settings");
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                search();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                search();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        // Otherwise Enter would save the settings and Escape would close the dialog
        search.addActionListener(e -> tree.requestFocusInWindow());
        search.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), CLEAR);
        search.getActionMap().put(CLEAR, new AbstractAction() {
            @Override
            public boolean isEnabled() {
                return !search.getText().isEmpty();
            }

            @Override
            public void actionPerformed(ActionEvent e) {
                search.setText("");
            }
        });
    }

    private JComponent createTreeScroll() {
        tree.setPlugins(plugins, null);
        JScrollPane scroll = new JScrollPane(tree);
        // The width stays when the search hides plugins
        int width = tree.getPreferredSize().width + 2 * scroll.getVerticalScrollBar().getPreferredSize().width;
        scroll.setPreferredSize(new Dimension(Math.min(width, MAX_TREE_WIDTH), 0));
        return scroll;
    }

    private void search() {
        List<String> words = List.of(search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+"));
        List<Plugin> found = new ArrayList<>();
        for (int i = 0; i < plugins.size(); i++) {
            if (pages.get(i).search(plugins.get(i).getSearchedText(), words)) {
                found.add(plugins.get(i));
            }
        }
        if (found.isEmpty()) {
            tree.setPlugins(found, null);
            showMessage("No settings match the search.");
        } else {
            current = found.contains(current) ? current : found.get(0);
            tree.setPlugins(found, current);
            showPage(current);
        }
    }

    private void pluginSelected(Plugin plugin) {
        if (plugin == null) {
            showMessage("Select a plugin to see its settings.");
        } else {
            current = plugin;
            showPage(plugin);
        }
    }

    private void showMessage(String text) {
        showPage(null);
        message.text(text).visible(true);
    }

    private boolean hasErrors(Plugin plugin) {
        int index = plugins.indexOf(plugin);
        return index < pages.size() && pages.get(index).hasErrors();
    }

    private void showPage(Plugin plugin) {
        message.visible(false);
        for (int i = 0; i < panels.size(); i++) {
            panels.get(i).visible(plugins.get(i) == plugin);
        }
    }

    private void updateValidity() {
        boolean valid = pages.stream().noneMatch(SettingsPage::hasErrors);
        saveButton.enabled(valid).tooltip(valid ? "" : "Correct the invalid values first");
        tree.repaint(); // shows plugins with errors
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
