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

import net.emustudio.emulib.plugin.PluginSetting;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Edits the value of one setting. The control depends on the setting type.
 */
abstract class SettingField {
    private final List<Runnable> changeListeners = new ArrayList<>();

    /**
     * Creates a control for a setting.
     *
     * @param setting declared setting
     * @return new field
     */
    static SettingField create(PluginSetting setting) {
        if (setting.getType() == PluginSetting.Type.LIST) {
            return new ListField(setting);
        }
        return createItem(setting, true);
    }

    /**
     * Creates a control for one value of the item type of a setting.
     *
     * @param setting   declared setting
     * @param allowNone whether the user can leave the value empty
     * @return new field
     */
    static SettingField createItem(PluginSetting setting, boolean allowNone) {
        if (!setting.getChoices().isEmpty()) {
            return new ChoiceField(setting.getChoices(), allowNone);
        }
        switch (setting.getItemType()) {
            case BOOLEAN:
                return new CheckBoxField();
            case FILE:
            case DIRECTORY:
                return new PathField(setting);
            default:
                return new TextField(setting.getItemType());
        }
    }

    abstract JComponent getComponent();

    /**
     * Reads the value from the control.
     *
     * @return value of the Java type of the setting, or null if the control is empty
     * @throws IllegalArgumentException with a message for the user if the input is not a value of the setting type
     */
    abstract Object getValue();

    /**
     * Shows a value in the control.
     *
     * @param value value of the Java type of the setting, or null
     */
    abstract void setValue(Object value);

    void addChangeListener(Runnable listener) {
        changeListeners.add(listener);
    }

    protected void fireChanged() {
        changeListeners.forEach(Runnable::run);
    }

    protected DocumentListener documentListener() {
        return new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                fireChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                fireChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                fireChanged();
            }
        };
    }

    /**
     * Text field for strings and numbers, and a formatted text field for dates and times.
     */
    static final class TextField extends SettingField {
        private final PluginSetting.Type type;
        private final JTextField text;

        TextField(PluginSetting.Type type) {
            this.type = type;
            if (SettingValues.isTemporal(type)) {
                JFormattedTextField formatted = new JFormattedTextField(new Formatter(type));
                formatted.setFocusLostBehavior(JFormattedTextField.PERSIST);
                formatted.setToolTipText("For example " + SettingValues.example(type).orElseThrow());
                this.text = formatted;
            } else {
                this.text = new JTextField();
            }
            boolean number = type == PluginSetting.Type.INTEGER || type == PluginSetting.Type.FLOAT;
            text.setColumns(number || SettingValues.isTemporal(type) ? 16 : 24);
            text.getDocument().addDocumentListener(documentListener());
        }

        @Override
        JTextField getComponent() {
            return text;
        }

        @Override
        Object getValue() {
            String value = text.getText();
            if (value.isBlank()) {
                return null;
            }
            return SettingValues.parse(type, value);
        }

        @Override
        void setValue(Object value) {
            text.setText(SettingValues.format(value));
        }
    }

    private static final class Formatter extends JFormattedTextField.AbstractFormatter {
        private final PluginSetting.Type type;

        Formatter(PluginSetting.Type type) {
            this.type = type;
        }

        @Override
        public Object stringToValue(String text) throws ParseException {
            if (text == null || text.isBlank()) {
                return null;
            }
            try {
                return SettingValues.parse(type, text);
            } catch (IllegalArgumentException e) {
                throw new ParseException(e.getMessage(), 0);
            }
        }

        @Override
        public String valueToString(Object value) {
            return SettingValues.format(value);
        }
    }

    /**
     * Text field with a button which opens a file chooser.
     */
    static final class PathField extends SettingField {
        private final PluginSetting setting;
        private final JTextField text = new JTextField(24);
        private final JPanel panel = new JPanel(new BorderLayout(5, 0));

        PathField(PluginSetting setting) {
            this.setting = setting;
            JButton browse = new JButton("Browse…");
            browse.addActionListener(e -> browse());
            text.getDocument().addDocumentListener(documentListener());
            panel.setOpaque(false);
            panel.add(text, BorderLayout.CENTER);
            panel.add(browse, BorderLayout.EAST);
        }

        @Override
        JComponent getComponent() {
            return panel;
        }

        JTextField getTextField() {
            return text;
        }

        @Override
        Object getValue() {
            String value = text.getText();
            if (value.isBlank()) {
                return null;
            }
            return SettingValues.parse(setting.getItemType(), value);
        }

        @Override
        void setValue(Object value) {
            text.setText(SettingValues.format(value));
        }

        private void browse() {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle(setting.getLabel());
            currentDirectory().ifPresent(directory -> chooser.setCurrentDirectory(directory.toFile()));
            if (setting.getItemType() == PluginSetting.Type.DIRECTORY) {
                chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            } else if (!setting.getExtensions().isEmpty()) {
                chooser.setFileFilter(new FileNameExtensionFilter(
                        setting.getLabel() + " (*." + String.join(", *.", setting.getExtensions()) + ")",
                        setting.getExtensions().toArray(new String[0])
                ));
            }
            if (chooser.showDialog(panel, "Select") == JFileChooser.APPROVE_OPTION) {
                text.setText(chooser.getSelectedFile().getPath());
            }
        }

        private Optional<Path> currentDirectory() {
            try {
                Path path = Path.of(text.getText().trim()).toAbsolutePath();
                if (Files.isDirectory(path)) {
                    return Optional.of(path);
                }
                return Optional.ofNullable(path.getParent()).filter(Files::isDirectory);
            } catch (InvalidPathException e) {
                return Optional.empty();
            }
        }
    }

    static final class CheckBoxField extends SettingField {
        private final JCheckBox checkBox = new JCheckBox();

        CheckBoxField() {
            checkBox.setOpaque(false);
            checkBox.addItemListener(e -> fireChanged());
        }

        @Override
        JCheckBox getComponent() {
            return checkBox;
        }

        @Override
        Object getValue() {
            return checkBox.isSelected();
        }

        @Override
        void setValue(Object value) {
            checkBox.setSelected(Boolean.TRUE.equals(value));
        }
    }

    /**
     * Drop-down list of declared choices.
     */
    static final class ChoiceField extends SettingField {
        private static final Object NONE = new Object();
        private final JComboBox<Object> comboBox = new JComboBox<>();

        ChoiceField(List<Object> choices, boolean allowNone) {
            if (allowNone) {
                comboBox.addItem(NONE);
            }
            choices.forEach(comboBox::addItem);
            comboBox.setRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                              boolean cellHasFocus) {
                    super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                    setText(value == NONE ? "(none)" : SettingValues.format(value));
                    return this;
                }
            });
            comboBox.addActionListener(e -> fireChanged());
        }

        @Override
        JComboBox<Object> getComponent() {
            return comboBox;
        }

        @Override
        Object getValue() {
            Object selected = comboBox.getSelectedItem();
            return selected == NONE ? null : selected;
        }

        @Override
        void setValue(Object value) {
            comboBox.setSelectedItem(value == null ? NONE : value);
        }
    }

    /**
     * List of values with buttons to add, edit, remove and move them.
     */
    static final class ListField extends SettingField {
        private final PluginSetting setting;
        private final DefaultListModel<Object> items = new DefaultListModel<>();
        private final JList<Object> list = new JList<>(items);
        private final JButton edit = new JButton("Edit…");
        private final JButton remove = new JButton("Remove");
        private final JButton up = new JButton("Move up");
        private final JButton down = new JButton("Move down");
        private final JPanel panel = new JPanel(new BorderLayout(5, 0));

        ListField(PluginSetting setting) {
            this.setting = setting;
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.setVisibleRowCount(4);
            list.setCellRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                              boolean cellHasFocus) {
                    super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                    setText(SettingValues.format(value));
                    return this;
                }
            });
            list.addListSelectionListener(e -> updateButtons());
            list.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && list.getSelectedIndex() >= 0) {
                        editSelected();
                    }
                }
            });

            JButton add = new JButton("Add…");
            add.addActionListener(e -> readItem(null).ifPresent(this::addItem));
            edit.addActionListener(e -> editSelected());
            remove.addActionListener(e -> removeSelected());
            up.addActionListener(e -> moveSelected(-1));
            down.addActionListener(e -> moveSelected(1));

            JPanel buttons = new JPanel(new GridLayout(0, 1, 0, 5));
            buttons.setOpaque(false);
            buttons.add(add);
            buttons.add(edit);
            buttons.add(remove);
            buttons.add(up);
            buttons.add(down);
            JPanel buttonColumn = new JPanel(new BorderLayout());
            buttonColumn.setOpaque(false);
            buttonColumn.add(buttons, BorderLayout.NORTH);

            panel.setOpaque(false);
            panel.add(new JScrollPane(list), BorderLayout.CENTER);
            panel.add(buttonColumn, BorderLayout.EAST);
            updateButtons();
        }

        @Override
        JComponent getComponent() {
            return panel;
        }

        @Override
        Object getValue() {
            return List.copyOf(Collections.list(items.elements()));
        }

        @Override
        void setValue(Object value) {
            items.clear();
            if (value != null) {
                ((List<?>) value).forEach(items::addElement);
            }
            updateButtons();
            fireChanged();
        }

        void addItem(Object item) {
            items.addElement(item);
            list.setSelectedIndex(items.size() - 1);
            fireChanged();
        }

        void select(int index) {
            list.setSelectedIndex(index);
        }

        void removeSelected() {
            int index = list.getSelectedIndex();
            if (index >= 0) {
                items.remove(index);
                list.setSelectedIndex(Math.min(index, items.size() - 1));
                fireChanged();
            }
        }

        void moveSelected(int offset) {
            int index = list.getSelectedIndex();
            int target = index + offset;
            if (index >= 0 && target >= 0 && target < items.size()) {
                items.add(target, items.remove(index));
                list.setSelectedIndex(target);
                fireChanged();
            }
        }

        private void editSelected() {
            int index = list.getSelectedIndex();
            if (index >= 0) {
                readItem(items.get(index)).ifPresent(item -> {
                    items.set(index, item);
                    fireChanged();
                });
            }
        }

        private Optional<Object> readItem(Object initial) {
            SettingField editor = SettingField.createItem(setting, false);
            editor.setValue(initial);
            String title = (initial == null ? "Add to " : "Edit in ") + setting.getLabel();
            while (JOptionPane.showConfirmDialog(
                    panel, editor.getComponent(), title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE
            ) == JOptionPane.OK_OPTION) {
                try {
                    Object item = editor.getValue();
                    if (item != null) {
                        return Optional.of(item);
                    }
                    JOptionPane.showMessageDialog(panel, "Enter a value", title, JOptionPane.ERROR_MESSAGE);
                } catch (IllegalArgumentException e) {
                    JOptionPane.showMessageDialog(panel, e.getMessage(), title, JOptionPane.ERROR_MESSAGE);
                }
            }
            return Optional.empty();
        }

        private void updateButtons() {
            int index = list.getSelectedIndex();
            edit.setEnabled(index >= 0);
            remove.setEnabled(index >= 0);
            up.setEnabled(index > 0);
            down.setEnabled(index >= 0 && index < items.size() - 1);
        }
    }
}
