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
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static java.util.stream.Collectors.toList;

public class ComputerConfig implements Closeable {
    private final FileConfig config;
    private final boolean persistent;
    private List<PluginConnection> migratedTapeConnections;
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
            ComputerConfig computer = new ComputerConfig(config, false);
            computer.migrateTapeConnections();
            return computer;
        } catch (RuntimeException e) {
            config.close();
            throw new IOException("Cannot load computer configuration " + path, e);
        }
    }

    public void save() {
        if (persistent) config.save();
    }

    public void recordOverriddenSetting(PluginConfig plugin, String key) {
        if (persistent) throw new IllegalStateException("CLI settings require a temporary computer configuration");
        overriddenSettings.computeIfAbsent(plugin.getPluginId(), id -> new HashSet<>()).add(key);
    }

    public Set<String> getOverriddenSettings(PluginConfig plugin) {
        return overriddenSettings.getOrDefault(plugin.getPluginId(), Set.of());
    }

    public static ComputerConfig load(Path configurationFile) {
        FileConfig config = autosavingConfig(configurationFile);
        try {
            config.load();
            ComputerConfig computer = new ComputerConfig(config);
            computer.migrateTapeConnections();
            return computer;
        } catch (RuntimeException e) {
            config.close();
            throw e;
        }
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
        setPlugin(config, PLUGIN_TYPE.COMPILER, compiler);
    }

    public Optional<PluginConfig> getCPU() {
        Optional<Config> pluginConfigOpt = config.getOptional(PLUGIN_TYPE.CPU.name());
        return pluginConfigOpt.map(PluginConfig::new);
    }

    public void setCPU(PluginConfig cpu) {
        setPlugin(config, PLUGIN_TYPE.CPU, cpu);
    }

    public Optional<PluginConfig> getMemory() {
        Optional<Config> pluginConfigOpt = config.getOptional(PLUGIN_TYPE.MEMORY.name());
        return pluginConfigOpt.map(PluginConfig::new);
    }

    public void setMemory(PluginConfig memory) {
        setPlugin(config, PLUGIN_TYPE.MEMORY, memory);
    }

    private static void setPlugin(Config root, PLUGIN_TYPE type, PluginConfig plugin) {
        if (plugin == null) {
            root.remove(type.name());
        } else {
            root.set(type.name(), copySubConfig(root, plugin.getConfig()));
        }
    }

    public List<PluginConfig> getDevices() {
        Optional<List<Config>> devicesConfig = config.getOptional(PLUGIN_TYPE.DEVICE.name());
        return devicesConfig
                .map(configs -> configs.stream().map(PluginConfig::new).collect(toList()))
                .orElse(Collections.emptyList());
    }

    public void setDevices(List<PluginConfig> devices) {
        setDevices(config, devices);
    }

    private static void setDevices(Config root, List<PluginConfig> devices) {
        setConfigList(root, PLUGIN_TYPE.DEVICE.name(), devices.stream().map(PluginConfig::getConfig));
    }

    public List<PluginConnection> getConnections() {
        List<PluginConnection> connections = new ArrayList<>(
                migratedTapeConnections == null ? readConnections() : migratedTapeConnections);
        CompilerConnectionMigration.migrate(this, connections);
        return connections;
    }

    private List<PluginConnection> readConnections() {
        Optional<List<Config>> rawConnections = config.getOptional("connections");
        return rawConnections.map(entries -> entries.stream().map(PluginConnection::new).collect(toList()))
                .orElse(Collections.emptyList());
    }

    private void migrateTapeConnections() {
        List<PluginConnection> connections = readConnections();
        List<PluginConnection> migrated = TapeConnectionMigration.migrate(this, connections);
        if (migrated != connections) {
            migratedTapeConnections = migrated;
        }
    }

    public void setConnections(List<PluginConnection> connections) {
        setConnections(config, connections);
        migratedTapeConnections = null;
    }

    private static void setConnections(Config root, List<PluginConnection> connections) {
        setConfigList(root, "connections", connections.stream().map(PluginConnection::getConfig));
    }

    private static void setConfigList(Config root, String key, Stream<Config> configs) {
        root.set(key, configs.map(config -> copySubConfig(root, config)).collect(toList()));
    }

    private static Config copySubConfig(Config root, Config config) {
        Config sub = root.createSubConfig();
        sub.addAll(config);
        return sub;
    }

    /** Applies all staged schema fields in a single autosave. */
    public void setSchema(PluginConfig compiler, PluginConfig cpu, PluginConfig memory,
                          List<PluginConfig> devices, List<PluginConnection> connections) {
        try {
            config.bulkUpdate(root -> {
                setPlugin(root, PLUGIN_TYPE.COMPILER, compiler);
                setPlugin(root, PLUGIN_TYPE.CPU, cpu);
                setPlugin(root, PLUGIN_TYPE.MEMORY, memory);
                setDevices(root, devices);
                setConnections(root, TapeConnectionMigration.preserveExplicitDefaults(cpu, devices, connections));
                // Night Config's Function overload triggers the autosave after the transaction.
                return null;
            });
            migratedTapeConnections = null;
        } catch (RuntimeException failure) {
            if (persistent) {
                try {
                    config.load();
                } catch (RuntimeException reloadError) {
                    failure.addSuppressed(reloadError);
                }
            }
            throw failure;
        }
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
