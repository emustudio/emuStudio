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
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.PluginSetting;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Settings of one plugin, stored in the {@code settings} table of the plugin in the computer configuration.
 * <p>
 * Only settings declared in the plugin descriptor are accessible. A stored value which does not match the declaration
 * is ignored with a warning, so the plugin sees no value. Stored settings which the plugin does not declare are left
 * untouched.
 */
@ThreadSafe
public class PluginSettingsImpl implements PluginSettings {
    private final static Logger LOGGER = LoggerFactory.getLogger(PluginSettingsImpl.class);

    private final PluginDescriptor descriptor;
    private final Config config;
    private final Object lock;
    private final Runnable save;

    /**
     * Creates settings which are not saved.
     *
     * @param descriptor descriptor of the plugin
     * @param config     settings of the plugin, used by nobody else
     */
    public PluginSettingsImpl(PluginDescriptor descriptor, Config config) {
        this(descriptor, config, new Object(), () -> {
        });
    }

    /**
     * Creates settings which are a part of a bigger configuration.
     *
     * @param descriptor descriptor of the plugin
     * @param config     settings of the plugin
     * @param lock       guards the whole configuration. Saving reads settings of all plugins, so all settings in the
     *                   configuration must share the lock, and the save must hold it too.
     * @param save       called after each change while holding the lock, to save the configuration
     */
    public PluginSettingsImpl(PluginDescriptor descriptor, Config config, Object lock, Runnable save) {
        this.descriptor = Objects.requireNonNull(descriptor);
        this.config = Objects.requireNonNull(config);
        this.lock = Objects.requireNonNull(lock);
        this.save = Objects.requireNonNull(save);
    }

    /**
     * Creates settings with the declared default values.
     *
     * @param descriptor descriptor of the plugin
     * @return new configuration with a value for each setting which has a default
     */
    public static Config defaults(PluginDescriptor descriptor) {
        Config config = Config.inMemory();
        for (PluginSetting setting : descriptor.getSettings()) {
            setting.getDefault().ifPresent(value -> config.set(List.of(setting.getName()), toConfigValue(value)));
        }
        return config;
    }

    /**
     * Returns names of stored settings which the plugin does not declare.
     *
     * @return names in the order of the configuration
     */
    public List<String> getUndeclaredNames() {
        synchronized (lock) {
            return config.valueMap().keySet().stream()
                    .filter(name -> descriptor.getSetting(name).isEmpty())
                    .collect(Collectors.toList());
        }
    }

    @Override
    public <T> Optional<T> get(String name, Class<T> type) {
        PluginSetting setting = declared(name);
        if (setting.getType() == PluginSetting.Type.LIST || setting.getType().getJavaType() != type) {
            throw new IllegalArgumentException(
                    "Setting '" + name + "' is of type " + setting.getType() + ", not " + type.getSimpleName()
            );
        }
        return read(setting).map(type::cast);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> Optional<List<T>> getList(String name, Class<T> itemType) {
        PluginSetting setting = declared(name);
        if (setting.getType() != PluginSetting.Type.LIST || setting.getItemType().getJavaType() != itemType) {
            throw new IllegalArgumentException(
                    "Setting '" + name + "' is not a list of " + itemType.getSimpleName() + ", but " + describe(setting)
            );
        }
        return read(setting).map(value -> (List<T>) value);
    }

    @Override
    public void set(String name, Object value) {
        Object converted = toConfigValue(declared(name).convert(value));
        synchronized (lock) {
            config.set(List.of(name), converted);
            save.run();
        }
    }

    @Override
    public void remove(String name) {
        declared(name);
        synchronized (lock) {
            config.remove(List.of(name));
            save.run();
        }
    }

    private PluginSetting declared(String name) {
        return descriptor.getSetting(name).orElseThrow(() -> new IllegalArgumentException(
                "Setting '" + name + "' is not declared in plugin " + descriptor.getTitle()
        ));
    }

    private Optional<Object> read(PluginSetting setting) {
        Object stored;
        synchronized (lock) {
            stored = config.get(List.of(setting.getName()));
        }
        if (stored == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(setting.convert(stored));
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Ignoring stored value of plugin {}: {}", descriptor.getTitle(), e.getMessage());
            return Optional.empty();
        }
    }

    static Object toConfigValue(Object value) {
        if (value instanceof Path) {
            return value.toString();
        }
        if (value instanceof List) {
            return ((List<?>) value).stream().map(PluginSettingsImpl::toConfigValue).collect(Collectors.toList());
        }
        return value;
    }

    private static String describe(PluginSetting setting) {
        if (setting.getType() == PluginSetting.Type.LIST) {
            return "a list of " + setting.getItemType();
        }
        return "of type " + setting.getType();
    }
}
