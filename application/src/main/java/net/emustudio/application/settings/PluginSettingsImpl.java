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
 * is ignored with a warning, so the plugin sees no value.
 */
@ThreadSafe
public class PluginSettingsImpl implements PluginSettings {
    private final static Logger LOGGER = LoggerFactory.getLogger(PluginSettingsImpl.class);

    private final PluginDescriptor descriptor;
    private final Config config;

    /**
     * @param descriptor descriptor of the plugin
     * @param config     settings of the plugin. Changes are saved if the configuration saves itself.
     */
    public PluginSettingsImpl(PluginDescriptor descriptor, Config config) {
        this.descriptor = Objects.requireNonNull(descriptor);
        this.config = Objects.requireNonNull(config);
    }

    @Override
    public synchronized <T> Optional<T> get(String name, Class<T> type) {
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
    public synchronized <T> Optional<List<T>> getList(String name, Class<T> itemType) {
        PluginSetting setting = declared(name);
        if (setting.getType() != PluginSetting.Type.LIST || setting.getItemType().getJavaType() != itemType) {
            throw new IllegalArgumentException(
                    "Setting '" + name + "' is not a list of " + itemType.getSimpleName() + ", but " + describe(setting)
            );
        }
        return read(setting).map(value -> (List<T>) value);
    }

    @Override
    public synchronized void set(String name, Object value) {
        Object converted = declared(name).convert(value);
        config.set(List.of(name), toConfigValue(converted));
    }

    @Override
    public synchronized void remove(String name) {
        declared(name);
        config.remove(List.of(name));
    }

    private PluginSetting declared(String name) {
        return descriptor.getSetting(name).orElseThrow(() -> new IllegalArgumentException(
                "Setting '" + name + "' is not declared in plugin " + descriptor.getTitle()
        ));
    }

    private Optional<Object> read(PluginSetting setting) {
        Object stored = config.get(List.of(setting.getName()));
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
