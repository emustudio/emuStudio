/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.settings;

import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.ui.LabelWidget;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.PluginSetting;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Window;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Edits the value of one setting. The widget depends on the setting type.
 */
abstract class SettingField {
    private static final int LABEL_LENGTH = 36;

    private final List<Runnable> changeListeners = new ArrayList<>();

    /**
     * Adds a widget for a setting to a container.
     *
     * @param container container
     * @param setting   declared setting
     * @param gui       makes a window for editing items of a list
     * @param dialogs   asks for files
     * @return new field
     */
    static SettingField create(Container<?> container, PluginSetting setting, GUI gui, Dialogs dialogs) {
        if (setting.getType() == PluginSetting.Type.LIST) {
            return new ListField(container, setting, gui, dialogs);
        }
        return createItem(container, setting.getLabel(), setting, true, dialogs);
    }

    /**
     * Adds a widget for one value of the item type of a setting to a container.
     *
     * @param container container
     * @param label     label of the widget, without a colon
     * @param setting   declared setting
     * @param allowNone whether the user can leave the value empty
     * @param dialogs   asks for files
     * @return new field
     */
    static SettingField createItem(Container<?> container, String label, PluginSetting setting, boolean allowNone,
                                   Dialogs dialogs) {
        if (!setting.getChoices().isEmpty()) {
            return new ChoiceField(container, label, setting.getChoices(), allowNone);
        }
        switch (setting.getItemType()) {
            case BOOLEAN:
                return new SwitchField(container, label);
            case FILE:
            case DIRECTORY:
                return new PathField(container, label, setting, dialogs);
            default:
                return new ValueField(container, label, setting.getItemType());
        }
    }

    /**
     * Reads the value from the widget.
     *
     * @return value of the Java type of the setting, or null if the widget is empty
     * @throws IllegalArgumentException with a message for the user if the input is not a value of the setting type
     */
    abstract Object getValue();

    /**
     * Shows a value in the widget. Listeners are not called.
     *
     * @param value value of the Java type of the setting, or null
     */
    abstract void setValue(Object value);

    /**
     * Shows or hides the widget with its label.
     */
    abstract void setVisible(boolean visible);

    /**
     * @param listener called when the user changes the value
     */
    void addChangeListener(Runnable listener) {
        changeListeners.add(listener);
    }

    protected void fireChanged() {
        changeListeners.forEach(Runnable::run);
    }

    /**
     * Labels are in more lines, because the longest one determines where the widgets of all settings start.
     */
    private static String fieldLabel(String label) {
        return LabelWidget.wrap(label + ":", LABEL_LENGTH);
    }

    /**
     * Text field for strings, numbers, dates and times.
     */
    static final class ValueField extends SettingField {
        private static final int SHORT_LENGTH = 16;

        private final PluginSetting.Type type;
        private final TextField text;

        ValueField(Container<?> container, String label, PluginSetting.Type type) {
            this.type = type;
            this.text = container.textField(fieldLabel(label)).onChange(value -> fireChanged());
            boolean number = type == PluginSetting.Type.INTEGER || type == PluginSetting.Type.FLOAT;
            if (number || SettingValues.isTemporal(type)) {
                text.length(SHORT_LENGTH);
            }
            if (SettingValues.isTemporal(type)) {
                text.length(SettingValues.example(type).orElseThrow().length() + 2)
                        .tooltip("For example " + SettingValues.example(type).orElseThrow());
            }
        }

        TextField getTextField() {
            return text;
        }

        @Override
        Object getValue() {
            String value = text.getText();
            return value.isBlank() ? null : SettingValues.parse(type, value);
        }

        @Override
        void setValue(Object value) {
            text.text(SettingValues.format(value));
        }

        @Override
        void setVisible(boolean visible) {
            text.visible(visible);
        }
    }

    /**
     * Text field with a button which asks for a file or a directory.
     */
    static final class PathField extends SettingField {
        private final PluginSetting setting;
        private final Dialogs dialogs;
        private final Panel row;
        private final TextField text;

        PathField(Container<?> container, String label, PluginSetting setting, Dialogs dialogs) {
            this.setting = setting;
            this.dialogs = Objects.requireNonNull(dialogs);
            this.row = container.row(fieldLabel(label));
            this.text = row.textField("").onChange(value -> fireChanged()).grow();
            row.button("Browse…", this::browse);
        }

        TextField getTextField() {
            return text;
        }

        @Override
        Object getValue() {
            String value = text.getText();
            return value.isBlank() ? null : SettingValues.parse(setting.getItemType(), value);
        }

        @Override
        void setValue(Object value) {
            text.text(SettingValues.format(value));
        }

        @Override
        void setVisible(boolean visible) {
            row.visible(visible);
        }

        private void browse() {
            Optional<Path> chosen;
            if (setting.getItemType() == PluginSetting.Type.DIRECTORY) {
                chosen = dialogs.chooseDirectory(setting.getLabel(), currentDirectory());
            } else {
                List<FileType> types = setting.getExtensions().isEmpty() ? List.of() : List.of(new FileType(
                        setting.getLabel(), setting.getExtensions().toArray(new String[0])
                ));
                chosen = dialogs.openFile(setting.getLabel(), currentDirectory(), types);
            }
            chosen.ifPresent(path -> {
                text.text(path.toString());
                fireChanged();
            });
        }

        private Path currentDirectory() {
            try {
                Path path = Path.of(text.getText().trim());
                Path media = ConfigFiles.getDefaultBasePath().resolve("media").resolve(path);
                path = Files.exists(media) && !path.toString().isEmpty() ? media : path.toAbsolutePath();
                if (Files.isDirectory(path)) {
                    return path;
                }
                return Optional.ofNullable(path.getParent()).filter(Files::isDirectory).orElse(null);
            } catch (InvalidPathException e) {
                return null;
            }
        }
    }

    static final class SwitchField extends SettingField {
        private final Toggle toggle;

        SwitchField(Container<?> container, String label) {
            this.toggle = container.toggle(LabelWidget.wrap(label, SettingsPage.LINE_LENGTH))
                    .onChange(on -> fireChanged());
        }

        Toggle getToggle() {
            return toggle;
        }

        @Override
        Object getValue() {
            return toggle.isOn();
        }

        @Override
        void setValue(Object value) {
            toggle.on(Boolean.TRUE.equals(value));
        }

        @Override
        void setVisible(boolean visible) {
            toggle.visible(visible);
        }
    }

    /**
     * Drop-down list of declared choices.
     */
    static final class ChoiceField extends SettingField {
        private final List<Optional<Object>> items = new ArrayList<>();
        private final Choice<Optional<Object>> choice;

        ChoiceField(Container<?> container, String label, List<Object> choices, boolean allowNone) {
            if (allowNone) {
                items.add(Optional.empty());
            }
            choices.forEach(item -> items.add(Optional.of(item)));
            this.choice = container.choice(fieldLabel(label), items)
                    .format(item -> item.map(SettingValues::format).orElse("(none)"))
                    .onChange(item -> fireChanged());
        }

        Choice<Optional<Object>> getChoice() {
            return choice;
        }

        @Override
        Object getValue() {
            return choice.getSelected().flatMap(item -> item).orElse(null);
        }

        @Override
        void setValue(Object value) {
            Optional<Object> item = Optional.ofNullable(value);
            if (items.contains(item)) {
                choice.select(item);
            }
        }

        @Override
        void setVisible(boolean visible) {
            choice.visible(visible);
        }
    }

    /**
     * List of values with buttons to add, edit, remove and move them.
     */
    static final class ListField extends SettingField {
        private final PluginSetting setting;
        private final GUI gui;
        private final Dialogs dialogs;
        private final Panel content;
        private final ListBox<Item> list;
        private final Button edit;
        private final Button remove;
        private final Button up;
        private final Button down;
        private List<Item> items = List.of();

        ListField(Container<?> container, PluginSetting setting, GUI gui, Dialogs dialogs) {
            this.setting = setting;
            this.gui = Objects.requireNonNull(gui);
            this.dialogs = Objects.requireNonNull(dialogs);

            this.content = container.column().grow();
            content.label(setting.getLabel() + ":").wrap(SettingsPage.LINE_LENGTH);
            this.list = content.listBox(items).grow()
                    .format(item -> SettingValues.format(item.value))
                    .onSelect(item -> updateButtons())
                    .onOpen(item -> editSelected());
            Panel buttons = content.row();
            buttons.button("Add…", () -> readItem(null).ifPresent(this::addItem));
            this.edit = buttons.button("Edit…", this::editSelected);
            this.remove = buttons.button("Remove", this::removeSelected);
            this.up = buttons.button("Move up", () -> moveSelected(-1));
            this.down = buttons.button("Move down", () -> moveSelected(1));
            updateButtons();
        }

        @Override
        Object getValue() {
            return items.stream().map(item -> item.value).collect(Collectors.toUnmodifiableList());
        }

        @Override
        void setValue(Object value) {
            items = (value == null)
                    ? List.of() : ((List<?>) value).stream().map(Item::new).collect(Collectors.toUnmodifiableList());
            list.items(items);
            updateButtons();
        }

        @Override
        void setVisible(boolean visible) {
            content.visible(visible);
        }

        void addItem(Object value) {
            List<Item> changed = new ArrayList<>(items);
            changed.add(new Item(value));
            change(changed, changed.size() - 1);
        }

        void select(int index) {
            list.select(items.get(index));
            updateButtons();
        }

        void removeSelected() {
            int index = selectedIndex();
            if (index >= 0) {
                List<Item> changed = new ArrayList<>(items);
                changed.remove(index);
                change(changed, Math.min(index, changed.size() - 1));
            }
        }

        void moveSelected(int offset) {
            int index = selectedIndex();
            int target = index + offset;
            if (index >= 0 && target >= 0 && target < items.size()) {
                List<Item> changed = new ArrayList<>(items);
                changed.add(target, changed.remove(index));
                change(changed, target);
            }
        }

        private void editSelected() {
            int index = selectedIndex();
            if (index >= 0) {
                readItem(items.get(index).value).ifPresent(value -> {
                    List<Item> changed = new ArrayList<>(items);
                    changed.set(index, new Item(value));
                    change(changed, index);
                });
            }
        }

        private int selectedIndex() {
            return list.getSelected().map(items::indexOf).orElse(-1);
        }

        private void change(List<Item> changed, int selected) {
            items = List.copyOf(changed);
            list.items(items);
            if (selected >= 0) {
                list.select(items.get(selected));
            }
            updateButtons();
            fireChanged();
        }

        private Optional<Object> readItem(Object initial) {
            Window window = gui.dialog((initial == null ? "Add to " : "Edit in ") + setting.getLabel());
            SettingField editor = SettingField.createItem(window, "Value", setting, false, dialogs);
            editor.setValue(initial);
            Label error = window.label("").style(Style.ERROR);
            editor.addChangeListener(() -> error.text(""));

            List<Object> result = new ArrayList<>();
            Panel buttons = window.row();
            buttons.label("").grow();
            buttons.button("OK", () -> {
                try {
                    Object value = editor.getValue();
                    if (value == null) {
                        error.text("Enter a value");
                    } else {
                        result.add(value);
                        window.close();
                    }
                } catch (IllegalArgumentException e) {
                    error.text(e.getMessage());
                }
            }).primary();
            buttons.button("Cancel", window::close);
            window.show();
            return result.stream().findFirst();
        }

        private void updateButtons() {
            int index = selectedIndex();
            edit.enabled(index >= 0);
            remove.enabled(index >= 0);
            up.enabled(index > 0);
            down.enabled(index >= 0 && index < items.size() - 1);
        }

        /**
         * An item compared by its identity, because the list can have equal values.
         */
        private static final class Item {
            private final Object value;

            Item(Object value) {
                this.value = value;
            }
        }
    }
}
