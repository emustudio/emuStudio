/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.file.FileConfig;
import net.emustudio.emulib.plugin.PluginDescriptor;

import java.io.Closeable;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static java.util.stream.Collectors.toList;

public class ComputerConfig implements Closeable {
    private static final String DESCRIPTION = "description";
    private static final String DOCUMENTATION_URL = "documentationUrl";
    private static final String FLOPPY_PLUGIN = "88-floppy.jar";
    private static final String CONTROLLER_TYPE = "controller_type";

    private final FileConfig config;

    public ComputerConfig(FileConfig config) {
        this.config = Objects.requireNonNull(config);
        migrateAltairDisks();
    }

    /**
     * Computers with Altair disks from version 0.50 cannot be opened without these changes, and installers keep existing
     * configurations. The file changes only when the configuration is saved for another reason.
     */
    private void migrateAltairDisks() {
        for (PluginConfig device : getDevices()) {
            String file = device.getPluginFile();
            if ("88-dcdd.jar".equals(file)) {
                device.setPluginFile(FLOPPY_PLUGIN);
            } else if ("88-mds.jar".equals(file)) {
                device.setPluginFile(FLOPPY_PLUGIN);
                device.getPluginSettings().set(CONTROLLER_TYPE, "MDS");
            } else if ("88-hdsk.jar".equals(file)) {
                Config settings = device.getPluginSettings();
                Object controllerType = settings.remove("controllerType");
                if (controllerType != null && !settings.contains(CONTROLLER_TYPE)) {
                    settings.set(CONTROLLER_TYPE, controllerType);
                }
            }
        }
    }

    public static ComputerConfig load(Path configurationFile) {
        FileConfig config = FileConfig.builder(configurationFile).concurrent().sync().autosave().build();
        config.load();

        return new ComputerConfig(config);
    }

    public static ComputerConfig create(String computerName, Path configurationFile) throws IOException {
        if (Files.exists(configurationFile)) {
            throw new IllegalArgumentException("Configuration already exists");
        }
        Files.createFile(configurationFile);
        FileConfig config = FileConfig.builder(configurationFile).concurrent().sync().autosave().build();
        config.set("name", computerName);

        return new ComputerConfig(config);
    }

    /**
     * Writes the configuration to the file. Plugin settings are saved this way, because changes inside plugin tables
     * are not saved automatically.
     * <p>
     * Holds the lock of this object, which guards settings of all plugins (see
     * {@link PluginSettingsImpl#PluginSettingsImpl(PluginDescriptor, Config, Object, Runnable)}).
     */
    public synchronized void save() {
        config.save();
    }

    public FileConfig getConfig() {
        return config;
    }

    public void copyTo(ComputerConfig other) {
        for (String key : List.of(DESCRIPTION, DOCUMENTATION_URL)) {
            config.getOptional(key).ifPresent(value -> other.config.set(key, value));
        }
        getCompiler().ifPresent(other::setCompiler);
        getCPU().ifPresent(other::setCPU);
        getMemory().ifPresent(other::setMemory);
        other.setDevices(getDevices());
        other.setConnections(getConnections());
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

    public Optional<String> getDescription() {
        return config.getOptional(DESCRIPTION);
    }

    /**
     * @param description description; a blank one is removed
     */
    public void setDescription(String description) {
        setOptionalText(DESCRIPTION, description);
    }

    /**
     * @return address of the user documentation; empty if it is missing or it is not a http or https address
     */
    public Optional<URI> getDocumentationUrl() {
        return getDocumentationAddress().flatMap(ComputerConfig::parseWebAddress);
    }

    /**
     * @return address of the user documentation as it is in the configuration, even if it is not valid
     */
    public Optional<String> getDocumentationAddress() {
        return config.getOptional(DOCUMENTATION_URL);
    }

    /**
     * @param address address of the user documentation; a blank one is removed
     */
    public void setDocumentationAddress(String address) {
        setOptionalText(DOCUMENTATION_URL, address);
    }

    private void setOptionalText(String key, String text) {
        if (text.isBlank()) {
            config.remove(key);
        } else {
            config.set(key, text.strip());
        }
    }

    /**
     * @return the parsed address; empty if it is not a http or https address
     */
    public static Optional<URI> parseWebAddress(String address) {
        try {
            URI uri = new URI(address);
            boolean isWeb = "https".equals(uri.getScheme()) || "http".equals(uri.getScheme());
            return isWeb && uri.getHost() != null ? Optional.of(uri) : Optional.empty();
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
    }

    public Optional<PluginConfig> getCompiler() {
        Optional<Config> pluginConfigOpt = config.getOptional(PluginDescriptor.Type.COMPILER.name());
        return pluginConfigOpt.map(PluginConfig::new);
    }

    public void setCompiler(PluginConfig compiler) {
        if (compiler == null) {
            config.remove(PluginDescriptor.Type.COMPILER.name());
        } else {
            Config sub = config.createSubConfig(); // to inherit autosave
            sub.addAll(compiler.getConfig());
            config.set(PluginDescriptor.Type.COMPILER.name(), sub);
        }
    }

    public Optional<PluginConfig> getCPU() {
        Optional<Config> pluginConfigOpt = config.getOptional(PluginDescriptor.Type.CPU.name());
        return pluginConfigOpt.map(PluginConfig::new);
    }

    public void setCPU(PluginConfig cpu) {
        if (cpu == null) {
            config.remove(PluginDescriptor.Type.CPU.name());
        } else {
            Config sub = config.createSubConfig();
            sub.addAll(cpu.getConfig());
            config.set(PluginDescriptor.Type.CPU.name(), sub);
        }
    }

    public Optional<PluginConfig> getMemory() {
        Optional<Config> pluginConfigOpt = config.getOptional(PluginDescriptor.Type.MEMORY.name());
        return pluginConfigOpt.map(PluginConfig::new);
    }

    public void setMemory(PluginConfig memory) {
        if (memory == null) {
            config.remove(PluginDescriptor.Type.MEMORY.name());
        } else {
            Config sub = config.createSubConfig();
            sub.addAll(memory.getConfig());
            config.set(PluginDescriptor.Type.MEMORY.name(), sub);
        }
    }

    public List<PluginConfig> getDevices() {
        Optional<List<Config>> devicesConfig = config.getOptional(PluginDescriptor.Type.DEVICE.name());
        if (devicesConfig.isEmpty()) {
            return Collections.emptyList();
        } else {
            return devicesConfig.get().stream().map(PluginConfig::new).collect(toList());
        }
    }

    public void setDevices(List<PluginConfig> devices) {
        List<Config> devicesConfig = devices.stream().map(d -> {
            Config sub = config.createSubConfig();
            sub.addAll(d.getConfig());
            return sub;
        }).collect(toList());
        config.set(PluginDescriptor.Type.DEVICE.name(), devicesConfig);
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
