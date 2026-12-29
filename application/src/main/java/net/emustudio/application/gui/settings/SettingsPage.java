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
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Settings of one plugin. Each declared setting has a widget with its description under it; invalid input is
 * explained there too.
 * <p>
 * The page shows the stored value, or the declared default if there is none. Saving writes the values of all
 * settings, so the defaults are stored too. An empty widget removes the value.
 */
final class SettingsPage {
    static final int LINE_LENGTH = 70;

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
     * Shows only settings which contain all searched words. A word can be also in the text about the plugin.
     *
     * @param pluginText text about the plugin
     * @param words      searched words in lower case
     * @return true if any setting was found
     */
    boolean search(String pluginText, List<String> words) {
        boolean found = false;
        for (PluginSetting setting : declared.values()) {
            String name = setting.getName();
            String text = String.join(" ", pluginText, setting.getLabel(), setting.getDescription().orElse(""), name)
                    .toLowerCase(Locale.ROOT);
            boolean matches = words.stream().allMatch(text::contains);
            fields.get(name).setVisible(matches);
            errors.get(name).visible(matches && getError(name).isPresent());
            found |= matches;
        }
        return found;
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
        return SettingValues.check(declared.get(name), value);
    }

    private Object storedOrDefault(PluginSetting setting) {
        return SettingValues.stored(settings, setting).or(setting::getDefault).orElse(null);
    }
}
