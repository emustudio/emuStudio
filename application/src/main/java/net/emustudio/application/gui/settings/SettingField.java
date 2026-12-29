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
import net.emustudio.emulib.ui.Key;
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
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Edits the value of one setting. The widget depends on the setting type.
 */
abstract class SettingField {
    private static final int LABEL_LENGTH = 36;

    private final List<Runnable> changeListeners = new ArrayList<>();
    private Optional<Label> description = Optional.empty();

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
        if (!setting.getItemLabels().isEmpty()) {
            return new LabeledListField(container, setting, gui, dialogs);
        }
        if (setting.getType() == PluginSetting.Type.LIST) {
            return new ListField(container, setting, gui, dialogs);
        }
        SettingField field = createItem(container, setting.getLabel(), setting, true, gui, dialogs);
        field.description = describe(container, setting);
        return field;
    }

    /**
     * Explains a setting below the last widget of a container.
     */
    private static Optional<Label> describe(Container<?> container, PluginSetting setting) {
        return setting.getDescription().map(text -> ((LabelWidget) container.label(text)).explainAbove()
                .wrap(SettingsPage.LINE_LENGTH).style(Style.MUTED));
    }

    /**
     * Adds a widget for one value of the item type of a setting to a container.
     *
     * @param container container
     * @param label     label of the widget, without a colon
     * @param setting   declared setting
     * @param allowNone whether the user can leave the value empty
     * @param gui       makes a window which waits for a key
     * @param dialogs   asks for files
     * @return new field
     */
    static SettingField createItem(Container<?> container, String label, PluginSetting setting, boolean allowNone,
                                   GUI gui, Dialogs dialogs) {
        if (!setting.getChoices().isEmpty()) {
            return new ChoiceField(container, label, setting, allowNone);
        }
        switch (setting.getItemType()) {
            case BOOLEAN:
                return new SwitchField(container, label);
            case FILE:
            case DIRECTORY:
                return new PathField(container, label, setting, dialogs);
            case KEY:
                return new KeyField(container, label, gui);
            default:
                return new ValueField(container, label, setting);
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
    abstract void showWidget(boolean visible);

    /**
     * Shows or hides the setting.
     */
    void setVisible(boolean visible) {
        showWidget(visible);
        description.ifPresent(label -> label.visible(visible));
    }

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
     * Asks for one item of a list.
     *
     * @param title      window title
     * @param initial    value to edit, or null
     * @param emptyValue returned if the user leaves the value empty; if null, the user must enter a value
     * @return new value; empty if the user cancelled the window
     */
    private static Optional<Object> readItem(String title, PluginSetting setting, Object initial, Object emptyValue,
                                             GUI gui, Dialogs dialogs) {
        Window window = gui.dialog(title);
        SettingField editor = createItem(window, "Value", setting, false, gui, dialogs);
        describe(window, setting);
        editor.setValue(initial);
        Label error = window.label("").style(Style.ERROR);
        editor.addChangeListener(() -> error.text(""));

        List<Object> result = new ArrayList<>();
        Panel buttons = window.row();
        buttons.label("").grow();
        buttons.button("OK", () -> {
            try {
                Object value = Optional.ofNullable(editor.getValue()).orElse(emptyValue);
                if (value == null) {
                    error.text("Enter a value");
                } else {
                    SettingValues.check(setting, List.of(value));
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

        private final PluginSetting setting;
        private final PluginSetting.Type type;
        private final TextField text;

        ValueField(Container<?> container, String label, PluginSetting setting) {
            this.setting = setting;
            this.type = setting.getItemType();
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
            text.text(SettingValues.format(setting, value));
        }

        @Override
        void showWidget(boolean visible) {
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
            text.text(SettingValues.format(setting, value));
        }

        @Override
        void showWidget(boolean visible) {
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

    /**
     * Button with a key. After a click, the user presses another one.
     */
    static final class KeyField extends SettingField {
        private static final String NO_KEY = "(none)";

        private final String label;
        private final GUI gui;
        private final Panel row;
        private final Button button;
        private Key.Code key;

        KeyField(Container<?> container, String label, GUI gui) {
            this.label = label;
            this.gui = Objects.requireNonNull(gui);
            this.row = container.row(fieldLabel(label));
            this.button = row.button(NO_KEY, this::askForKey).tooltip("Click to set another key");
        }

        @Override
        Object getValue() {
            return key;
        }

        @Override
        void setValue(Object value) {
            key = (Key.Code) value;
            button.text((key == null) ? NO_KEY : key.toString());
        }

        @Override
        void showWidget(boolean visible) {
            row.visible(visible);
        }

        private void askForKey() {
            Window window = gui.dialog(label);
            window.label("Press the key, or close this window to keep the current one.");
            window.onKey(event -> {
                Key.Code code = event.getKey().getCode();
                if (event.isPressed() && code != Key.Code.OTHER) {
                    setValue(code);
                    window.close();
                    fireChanged();
                }
                return true;
            });
            window.show();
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
        void showWidget(boolean visible) {
            toggle.visible(visible);
        }
    }

    /**
     * Drop-down list of declared choices.
     */
    static final class ChoiceField extends SettingField {
        private final List<Optional<Object>> items = new ArrayList<>();
        private final Choice<Optional<Object>> choice;

        ChoiceField(Container<?> container, String label, PluginSetting setting, boolean allowNone) {
            if (allowNone) {
                items.add(Optional.empty());
            }
            setting.getChoices().forEach(item -> items.add(Optional.of(item)));
            this.choice = container.choice(fieldLabel(label), items)
                    .format(item -> item.map(value -> SettingValues.format(setting, value)).orElse("(none)"))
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
        void showWidget(boolean visible) {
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
            describe(content, setting);
            this.list = content.listBox(items).grow()
                    .format(item -> SettingValues.format(setting, item.value))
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
        void showWidget(boolean visible) {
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
            String title = (initial == null ? "Add to " : "Edit in ") + setting.getLabel();
            return SettingField.readItem(title, setting, initial, null, gui, dialogs);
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

    /**
     * List with a row for each declared label, such as a disk drive. Clearing or replacing a value does not move the
     * other ones.
     */
    static final class LabeledListField extends SettingField {
        private final PluginSetting setting;
        private final Object emptyValue;
        private final GUI gui;
        private final Dialogs dialogs;
        private final Panel content;
        private final ListBox<Integer> list;
        private final Button edit;
        private final Button clear;
        private final Button up;
        private final Button down;
        private final List<Object> values = new ArrayList<>(); // at least one for each label

        LabeledListField(Container<?> container, PluginSetting setting, GUI gui, Dialogs dialogs) {
            this.setting = setting;
            this.emptyValue = SettingValues.emptyItem(setting.getItemType());
            this.gui = Objects.requireNonNull(gui);
            this.dialogs = Objects.requireNonNull(dialogs);

            this.content = container.column().grow();
            content.label(setting.getLabel() + ":").wrap(SettingsPage.LINE_LENGTH);
            describe(content, setting);
            this.list = content.listBox(List.<Integer>of()).grow()
                    .format(this::format)
                    .itemStyle(row -> isEmpty(row) ? Set.of(Style.MUTED) : Set.of())
                    .onSelect(row -> updateButtons())
                    .onOpen(row -> editSelected());
            Panel buttons = content.row();
            this.edit = buttons.button("Edit…", this::editSelected);
            this.clear = buttons.button("Clear", this::clearSelected);
            this.up = buttons.button("Move up", () -> moveSelected(-1));
            this.down = buttons.button("Move down", () -> moveSelected(1));
            setValue(null);
        }

        @Override
        Object getValue() {
            int size = values.size();
            while (size > 0 && isEmpty(size - 1)) {
                size--;
            }
            return List.copyOf(values.subList(0, size));
        }

        @Override
        void setValue(Object value) {
            values.clear();
            if (value != null) {
                values.addAll((List<?>) value);
            }
            while (values.size() < setting.getItemLabels().size()) {
                values.add(emptyValue);
            }
            list.items(IntStream.range(0, values.size()).boxed().collect(Collectors.toUnmodifiableList()));
            updateButtons();
        }

        @Override
        void showWidget(boolean visible) {
            content.visible(visible);
        }

        ListBox<Integer> getList() {
            return list;
        }

        void select(int row) {
            list.select(row);
            updateButtons();
        }

        void setSelected(Object value) {
            list.getSelected().ifPresent(row -> {
                values.set(row, value);
                changed(row);
            });
        }

        void clearSelected() {
            setSelected(emptyValue);
        }

        /**
         * Swaps the value with the one above or below it.
         */
        void moveSelected(int offset) {
            list.getSelected().map(row -> row + offset).filter(row -> row >= 0 && row < values.size()).ifPresent(row -> {
                Collections.swap(values, row - offset, row);
                changed(row);
            });
        }

        private void editSelected() {
            list.getSelected().ifPresent(row -> {
                Object initial = isEmpty(row) ? null : values.get(row);
                SettingField.readItem(getLabel(row) + " - " + setting.getLabel(), setting, initial, emptyValue, gui, dialogs)
                        .ifPresent(this::setSelected);
            });
        }

        private void changed(int row) {
            select(row); // draws the values again
            fireChanged();
        }

        private String format(int row) {
            return getLabel(row) + ": " + (isEmpty(row) ? "" : SettingValues.format(setting, values.get(row)));
        }

        // The stored list can be longer than the labels; the plugin decides if that is an error
        private String getLabel(int row) {
            List<String> labels = setting.getItemLabels();
            return row < labels.size() ? labels.get(row) : "Item " + (row + 1);
        }

        private boolean isEmpty(int row) {
            return emptyValue.equals(values.get(row));
        }

        private void updateButtons() {
            int row = list.getSelected().orElse(-1);
            edit.enabled(row >= 0);
            clear.enabled(row >= 0 && !isEmpty(row));
            up.enabled(row > 0);
            down.enabled(row >= 0 && row < values.size() - 1);
        }
    }
}
