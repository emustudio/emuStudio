/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy;

import net.emustudio.emulib.application.PluginSettings;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class TestSettings implements PluginSettings {
    public final Map<String, Object> values = new HashMap<>();

    public TestSettings with(String name, Object value) {
        values.put(name, value);
        return this;
    }

    @Override
    public <T> Optional<T> get(String name, Class<T> type) {
        return Optional.ofNullable(values.get(name)).map(type::cast);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> Optional<List<T>> getList(String name, Class<T> itemType) {
        return Optional.ofNullable((List<T>) values.get(name));
    }

    @Override
    public void set(String name, Object value) {
        values.put(name, value);
    }

    @Override
    public void remove(String name) {
        values.remove(name);
    }
}
