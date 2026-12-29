/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class BasicSettingsImpl {
    private final Config config;
    private final Runnable save;

    public BasicSettingsImpl(Config config, Runnable save) {
        this.config = Objects.requireNonNull(config);
        this.save = Objects.requireNonNull(save);
    }

    public boolean contains(String key) {
        return config.contains(key);
    }

    public void remove(String key) {
        config.remove(key);
        save.run();
    }

    public Optional<String> getString(String key) {
        return config.getOptional(key);
    }

    public String getString(String key, String defaultValue) {
        return config.<String>getOptional(key).orElse(defaultValue);
    }

    public Optional<Boolean> getBoolean(String key) {
        return config.getOptional(key);
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        return config.<Boolean>getOptional(key).orElse(defaultValue);
    }

    public Optional<Integer> getInt(String key) {
        return config.getOptional(key);
    }

    public int getInt(String key, int defaultValue) {
        return config.getOptionalInt(key).orElse(defaultValue);
    }

    public Optional<Long> getLong(String key) {
        return config.getOptional(key);
    }

    public long getLong(String key, long defaultValue) {
        return config.getOptionalLong(key).orElse(defaultValue);
    }

    public Optional<Double> getDouble(String key) {
        return config.getOptional(key);
    }

    public double getDouble(String key, double defaultValue) {
        return config.<Double>getOptional(key).orElse(defaultValue);
    }

    public List<String> getArray(String key) {
        return config.<List<String>>getOptional(key).orElse(Collections.emptyList());
    }

    public List<String> getArray(String key, List<String> defaultValue) {
        return config.<List<String>>getOptional(key).orElse(defaultValue);
    }

    public void setString(String key, String value) {
        config.set(key, value);
        save.run();
    }

    public void setBoolean(String key, boolean value) {
        config.set(key, value);
        save.run();
    }

    public void setInt(String key, int value) {
        config.set(key, value);
        save.run();
    }

    public void setLong(String key, long value) {
        config.set(key, value);
        save.run();
    }

    public void setDouble(String key, double value) {
        config.set(key, value);
        save.run();
    }

    public void setArray(String key, List<String> value) {
        config.set(key, value);
        save.run();
    }
}
