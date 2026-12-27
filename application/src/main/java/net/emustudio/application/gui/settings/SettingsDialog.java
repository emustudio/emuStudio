/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.gui.settings;

import net.emustudio.application.gui.ExtendedDialogs;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Settings of plugins, with one page for each plugin. The pages are made from the settings declared in plugin
 * descriptors.
 */
public final class SettingsDialog extends JDialog {
    private static final Logger LOGGER = LoggerFactory.getLogger(SettingsDialog.class);
    private static final Color ERROR_COLOR = new Color(0xb00020);
    private static final int MAX_HEIGHT = 640;

    private final List<SettingsPage> pages = new ArrayList<>();
    private final Runnable save;
    private final ExtendedDialogs dialogs;
    private final JButton btnSave = new JButton("Save");
    private final JList<Plugin> pluginList;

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
     * @param parent  owner window
     * @param plugins plugins whose settings are edited; at least one
     * @param save    called after the values are written, to save them
     * @param dialogs shows errors
     */
    public SettingsDialog(Window parent, List<Plugin> plugins, Runnable save, ExtendedDialogs dialogs) {
        super(parent, plugins.size() == 1 ? "Settings of " + plugins.get(0).title : "Settings",
                ModalityType.APPLICATION_MODAL);
        if (plugins.isEmpty()) {
            throw new IllegalArgumentException("There are no plugins to set");
        }
        this.save = Objects.requireNonNull(save);
        this.dialogs = Objects.requireNonNull(dialogs);

        CardLayout cards = new CardLayout();
        JPanel pageCards = new JPanel(cards);
        for (int i = 0; i < plugins.size(); i++) {
            Plugin plugin = plugins.get(i);
            SettingsPage page = new SettingsPage(plugin.descriptor, plugin.settings);
            page.addValidityListener(this::updateValidity);
            pages.add(page);
            JScrollPane scroll = new JScrollPane(
                    page, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
            );
            scroll.setBorder(BorderFactory.createEmptyBorder());
            pageCards.add(scroll, String.valueOf(i));
        }

        pluginList = new JList<>(plugins.toArray(new Plugin[0]));
        pluginList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        pluginList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
                if (pages.get(index).hasErrors()) {
                    setForeground(isSelected ? getForeground() : ERROR_COLOR);
                    setToolTipText("Some values are invalid");
                } else {
                    setToolTipText(null);
                }
                return this;
            }
        });
        pluginList.addListSelectionListener(e -> {
            if (pluginList.getSelectedIndex() >= 0) {
                cards.show(pageCards, String.valueOf(pluginList.getSelectedIndex()));
            }
        });
        pluginList.setSelectedIndex(0);

        JPanel content = new JPanel(new BorderLayout(10, 10));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        if (plugins.size() > 1) {
            content.add(new JScrollPane(pluginList), BorderLayout.WEST);
        }
        content.add(pageCards, BorderLayout.CENTER);
        content.add(createButtons(), BorderLayout.SOUTH);
        setContentPane(content);

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        getRootPane().setDefaultButton(btnSave);
        getRootPane().registerKeyboardAction(
                e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW
        );
        updateValidity();
        pack();
        int width = Math.max(getWidth(), 480);
        int height = Math.max(getHeight(), 240);
        if (height > MAX_HEIGHT) {
            height = MAX_HEIGHT;
            width += UIManager.getInt("ScrollBar.width") > 0 ? UIManager.getInt("ScrollBar.width") : 16;
        }
        setMinimumSize(new Dimension(Math.min(width, 480), Math.min(height, 240)));
        setSize(width, height);
        setLocationRelativeTo(parent);
    }

    private JPanel createButtons() {
        JLabel note = new JLabel("Changes take effect when the computer is opened next time.");
        note.setForeground(SettingsPage.hintColor());

        JButton btnCancel = new JButton("Cancel");
        btnCancel.addActionListener(e -> dispose());
        btnSave.addActionListener(e -> saveAndClose());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 5, 0));
        buttons.add(btnSave);
        buttons.add(btnCancel);

        JPanel panel = new JPanel(new BorderLayout(10, 0));
        panel.add(note, BorderLayout.CENTER);
        panel.add(buttons, BorderLayout.EAST);
        return panel;
    }

    private void updateValidity() {
        boolean valid = pages.stream().noneMatch(SettingsPage::hasErrors);
        btnSave.setEnabled(valid);
        btnSave.setToolTipText(valid ? null : "Correct the invalid values first");
        if (pluginList != null) {
            pluginList.repaint();
        }
    }

    private void saveAndClose() {
        try {
            pages.forEach(SettingsPage::save);
            save.run();
            dispose();
        } catch (RuntimeException e) {
            LOGGER.error("Could not save settings", e);
            dialogs.showError("Could not save settings: " + e.getMessage(), "Settings");
        }
    }
}
