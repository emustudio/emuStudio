/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.file.FileConfig;
import com.electronwill.nightconfig.core.io.WritingMode;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static java.util.stream.Collectors.toList;

public class ComputerConfig implements Closeable {
    private final FileConfig config;
    private final boolean persistent;
    private final Map<String, Set<String>> overriddenSettings = new HashMap<>();

    public ComputerConfig(FileConfig config) {
        this(config, true);
    }

    private ComputerConfig(FileConfig config, boolean persistent) {
        this.config = Objects.requireNonNull(config);
        this.persistent = persistent;
    }

    public static ComputerConfig loadForAutomation(Path path) throws IOException {
        if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
            throw new IOException("Cannot read computer configuration: " + path);
        }
        FileConfig config = FileConfig.builder(path).sync().build();
        try {
            config.load();
            return new ComputerConfig(config, false);
        } catch (RuntimeException e) {
            config.close();
            throw new IOException("Cannot load computer configuration " + path, e);
        }
    }

    public void save() {
        if (persistent) config.save();
    }

    public void overrideSetting(PluginConfig plugin, String key, Object value) {
        if (persistent) throw new IllegalStateException("CLI settings require a temporary computer configuration");
        plugin.getPluginSettings().set(key, value);
        overriddenSettings.computeIfAbsent(plugin.getPluginId(), id -> new HashSet<>()).add(key);
    }

    public Set<String> getOverriddenSettings(PluginConfig plugin) {
        return overriddenSettings.getOrDefault(plugin.getPluginId(), Set.of());
    }

    public static ComputerConfig load(Path configurationFile) {
        FileConfig config = autosavingConfig(configurationFile);
        config.load();

        return new ComputerConfig(config);
    }

    public static ComputerConfig create(String computerName, Path configurationFile) throws IOException {
        if (Files.exists(configurationFile)) {
            throw new IllegalArgumentException("Configuration already exists");
        }
        Files.createFile(configurationFile);
        FileConfig config = autosavingConfig(configurationFile);
        config.set("name", computerName);

        return new ComputerConfig(config);
    }

    private static FileConfig autosavingConfig(Path path) {
        return FileConfig.builder(path).sync().autosave().writingMode(WritingMode.REPLACE_ATOMIC).build();
    }

    public FileConfig getConfig() {
        return config;
    }

    public void copyTo(ComputerConfig other) {
        getCompiler().ifPresent(other::setCompiler);
        getCPU().ifPresent(other::setCPU);
        getMemory().ifPresent(other::setMemory);
        other.setDevices(getDevices());
        other.setConnections(getConnections());
        Object debugger = config.get(DebuggerConfig.SECTION);
        if (debugger instanceof Config) other.config.set(DebuggerConfig.SECTION, Config.copy((Config) debugger));
    }

    public Path getPath() {
        return config.getNioPath();
    }

    public String getName() {
        return config.get("name");
    }

    public void setName(String name) {
        config.set("name", Objects.requireNonNull(name));
    }

    public Optional<PluginConfig> getCompiler() {
        Optional<Config> pluginConfigOpt = config.getOptional(PLUGIN_TYPE.COMPILER.name());
        return pluginConfigOpt.map(PluginConfig::new);
    }

    public void setCompiler(PluginConfig compiler) {
        if (compiler == null) {
            config.remove(PLUGIN_TYPE.COMPILER.name());
        } else {
            Config sub = config.createSubConfig(); // to inherit autosave
            sub.addAll(compiler.getConfig());
            config.set(PLUGIN_TYPE.COMPILER.name(), sub);
        }
    }

    public Optional<PluginConfig> getCPU() {
        Optional<Config> pluginConfigOpt = config.getOptional(PLUGIN_TYPE.CPU.name());
        return pluginConfigOpt.map(PluginConfig::new);
    }

    public void setCPU(PluginConfig cpu) {
        if (cpu == null) {
            config.remove(PLUGIN_TYPE.CPU.name());
        } else {
            Config sub = config.createSubConfig();
            sub.addAll(cpu.getConfig());
            config.set(PLUGIN_TYPE.CPU.name(), sub);
        }
    }

    public Optional<PluginConfig> getMemory() {
        Optional<Config> pluginConfigOpt = config.getOptional(PLUGIN_TYPE.MEMORY.name());
        return pluginConfigOpt.map(PluginConfig::new);
    }

    public void setMemory(PluginConfig memory) {
        if (memory == null) {
            config.remove(PLUGIN_TYPE.MEMORY.name());
        } else {
            Config sub = config.createSubConfig();
            sub.addAll(memory.getConfig());
            config.set(PLUGIN_TYPE.MEMORY.name(), sub);
        }
    }

    public List<PluginConfig> getDevices() {
        Optional<List<Config>> devicesConfig = config.getOptional(PLUGIN_TYPE.DEVICE.name());
        return devicesConfig
                .map(configs -> configs.stream().map(PluginConfig::new).collect(toList()))
                .orElse(Collections.emptyList());
    }

    public void setDevices(List<PluginConfig> devices) {
        List<Config> devicesConfig = devices.stream().map(d -> {
            Config sub = config.createSubConfig();
            sub.addAll(d.getConfig());
            return sub;
        }).collect(toList());
        config.set(PLUGIN_TYPE.DEVICE.name(), devicesConfig);
    }

    public List<PluginConnection> getConnections() {
        Optional<List<Config>> rawConnections = config.getOptional("connections");

        return rawConnections
                .map(connections -> connections.stream().map(PluginConnection::new).collect(toList()))
                .orElse(Collections.emptyList());
    }

    public void setConnections(List<PluginConnection> connections) {
        List<Config> configs = connections.stream().map(c -> {
            Config sub = config.createSubConfig();
            sub.addAll(c.getConfig());
            return sub;
        }).collect(toList());
        config.set("connections", configs);
    }

    @Override
    public void close() {
        config.close();
    }

    @Override
    public String toString() {
        return getName();
    }
}
