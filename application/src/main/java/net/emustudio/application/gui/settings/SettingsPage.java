/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.settings;

import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.PluginSetting;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Style;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Settings of one plugin. Each declared setting has a widget; invalid input is explained under it.
 * <p>
 * The page shows the stored value, or the declared default if there is none. Saving writes the values of all
 * settings, so the defaults are stored too. An empty widget removes the value.
 */
final class SettingsPage {
    private static final int LINE_LENGTH = 70;

    private final PluginSettings settings;
    private final Map<String, PluginSetting> declared = new LinkedHashMap<>();
    private final Map<String, SettingField> fields = new LinkedHashMap<>();
    private final Map<String, Label> errors = new LinkedHashMap<>();
    private final List<Runnable> validityListeners = new ArrayList<>();

    /**
     * Adds widgets for all settings to a container.
     *
     * @param container  container; its widgets are below each other
     * @param descriptor descriptor which declares the settings
     * @param settings   settings to edit
     * @param gui        makes windows for editing items of lists
     * @param dialogs    asks for files
     */
    SettingsPage(Container<?> container, PluginDescriptor descriptor, PluginSettings settings, GUI gui,
                 Dialogs dialogs) {
        this.settings = Objects.requireNonNull(settings);

        descriptor.getDescription().ifPresent(
                description -> container.label(description).wrap(LINE_LENGTH).style(Style.MUTED)
        );
        for (PluginSetting setting : descriptor.getSettings()) {
            SettingField field = SettingField.create(container, setting, gui, dialogs);
            field.setValue(storedOrDefault(setting));

            declared.put(setting.getName(), setting);
            fields.put(setting.getName(), field);
            errors.put(setting.getName(), container.label("").wrap(LINE_LENGTH).style(Style.ERROR));
            field.addChangeListener(() -> {
                validate(setting.getName());
                validityListeners.forEach(Runnable::run);
            });
            validate(setting.getName());
        }
    }

    /**
     * @return true if any setting has invalid input
     */
    boolean hasErrors() {
        return errors.keySet().stream().anyMatch(name -> getError(name).isPresent());
    }

    Optional<String> getError(String name) {
        try {
            checkedValue(name);
            return Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.of(e.getMessage());
        }
    }

    SettingField getField(String name) {
        return fields.get(name);
    }

    void addValidityListener(Runnable listener) {
        validityListeners.add(listener);
    }

    /**
     * Writes values of all settings.
     *
     * @throws IllegalArgumentException if any input is invalid
     */
    void save() {
        for (String name : fields.keySet()) {
            Object value = checkedValue(name);
            if (value == null) {
                settings.remove(name);
            } else {
                settings.set(name, value);
            }
        }
    }

    private void validate(String name) {
        Optional<String> error = getError(name);
        errors.get(name).text(error.orElse("")).visible(error.isPresent());
    }

    private Object checkedValue(String name) {
        Object value = fields.get(name).getValue();
        if (value == null) {
            return null;
        }
        try {
            return declared.get(name).convert(value);
        } catch (IllegalArgumentException e) {
            String message = e.getCause() instanceof IllegalArgumentException ? e.getCause().getMessage() : e.getMessage();
            throw new IllegalArgumentException(Character.toUpperCase(message.charAt(0)) + message.substring(1), e);
        }
    }

    private Object storedOrDefault(PluginSetting setting) {
        Optional<?> stored = setting.getType() == PluginSetting.Type.LIST
                ? settings.getList(setting.getName(), setting.getItemType().getJavaType())
                : settings.get(setting.getName(), setting.getType().getJavaType());
        return stored.map(Object.class::cast).or(setting::getDefault).orElse(null);
    }
}
