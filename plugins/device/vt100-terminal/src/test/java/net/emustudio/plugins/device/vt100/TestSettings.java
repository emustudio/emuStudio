/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.application.settings.PluginSettings;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

class TestSettings implements PluginSettings {
    final Map<String, Object> values = new HashMap<>();

    static TestSettings headless() {
        return new TestSettings().with(EMUSTUDIO_NO_GUI, true);
    }

    static TestSettings gui() {
        return new TestSettings().with(EMUSTUDIO_NO_GUI, false);
    }

    TestSettings with(String key, Object value) {
        values.put(key, value);
        return this;
    }

    @Override
    public Optional<String> getString(String key) {
        return Optional.ofNullable(values.get(key)).map(String::valueOf);
    }

    @Override
    public Optional<Boolean> getBoolean(String key) {
        return getString(key).map(Boolean::parseBoolean);
    }

    @Override
    public Optional<Integer> getInt(String key) {
        return getString(key).map(Integer::parseInt);
    }

    @Override
    public Optional<Long> getLong(String key) {
        return getString(key).map(Long::parseLong);
    }

    @Override
    public Optional<Double> getDouble(String key) {
        return getString(key).map(Double::parseDouble);
    }

    @Override
    public List<String> getArray(String key) {
        return List.of();
    }

    @Override
    public Optional<PluginSettings> getSubSettings(String key) {
        return Optional.empty();
    }

    @Override
    public PluginSettings setSubSettings(String key) {
        return this;
    }

    @Override
    public void set(String key, Object value) {
        values.put(key, value);
    }
}
