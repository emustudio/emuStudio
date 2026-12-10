/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.concurrent.NotThreadSafe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@NotThreadSafe
public class ConfigFiles {
    private static final Logger LOGGER = LoggerFactory.getLogger(ConfigFiles.class);
    private final static String DIR_CONFIG = "config";
    private final static String DIR_CPU = "cpu";
    private final static String DIR_COMPILER = "compiler";
    private final static String DIR_MEMORY = "memory";
    private final static String DIR_DEVICE = "device";

    private final static Map<PLUGIN_TYPE, String> PLUGIN_SUBDIRS = Map.of(
            PLUGIN_TYPE.COMPILER, DIR_COMPILER,
            PLUGIN_TYPE.CPU, DIR_CPU,
            PLUGIN_TYPE.MEMORY, DIR_MEMORY,
            PLUGIN_TYPE.DEVICE, DIR_DEVICE
    );
    private static volatile Path configBasePath = defaultBasePath();
    private static volatile Path pluginsBasePath = defaultBasePath();

    public static void setBasePaths(Path configBasePath, Path pluginsBasePath) {
        ConfigFiles.configBasePath = normalize(configBasePath);
        ConfigFiles.pluginsBasePath = normalize(pluginsBasePath);
    }

    public static Path getConfigBasePath() {
        return configBasePath;
    }

    public static Optional<ComputerConfig> loadConfiguration(String computerName) throws IOException {
        return loadConfigurations().stream().filter(config -> config.getName().equals(computerName)).findAny();
    }

    public static Optional<ComputerConfig> loadConfiguration(int computerIndex) throws IOException {
        return Optional.ofNullable(loadConfigurations().get(computerIndex));
    }

    public static Optional<ComputerConfig> loadConfiguration(Path computerPath) {
        return Optional.of(ComputerConfig.load(computerPath));
    }

    public static List<String> listConfigurationNames() throws IOException {
        return loadConfigurations().stream().map(ComputerConfig::getName).collect(Collectors.toList());
    }

    public static List<ComputerConfig> loadConfigurations() throws IOException {
        return loadConfigurations(configBasePath);
    }

    public static List<ComputerConfig> loadConfigurations(Path basePath) throws IOException {
        if (!Files.exists(basePath.resolve(DIR_CONFIG))) {
            return Collections.emptyList();
        }
        try (Stream<Path> configFiles = Files.list(basePath.resolve(DIR_CONFIG))) {
            return configFiles
                    .filter(p -> !Files.isDirectory(p) && Files.isReadable(p))
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return !name.endsWith(".new.tmp") && !name.contains(".new.tmp.");
                    })
                    .flatMap(p -> {
                        try {
                            return Stream.of(ComputerConfig.load(p));
                        } catch (Exception e) {
                            LOGGER.warn("Could not load computer configuration {}", p, e);
                            return Stream.empty();
                        }
                    })
                    .filter(c -> c.getName() != null)
                    .sorted(Comparator.comparing(ComputerConfig::getName))
                    .collect(Collectors.toList());
        }
    }

    public static Path getAbsolutePluginPath(String relativePluginPath, PLUGIN_TYPE pluginType) {
        Path basicPath = Path.of(relativePluginPath);
        if (basicPath.isAbsolute()) {
            return basicPath;
        } else {
            Path pluginBasePath = pluginsBasePath.resolve(PLUGIN_SUBDIRS.get(pluginType));
            return pluginBasePath.resolve(relativePluginPath);
        }
    }

    public static List<String> listPluginFiles(PLUGIN_TYPE pluginType) throws IOException {
        Path pluginBasePath = pluginsBasePath.resolve(PLUGIN_SUBDIRS.get(pluginType));
        try (Stream<Path> paths = Files.list(pluginBasePath)) {
            return paths
                    .filter(p -> !Files.isDirectory(p) && Files.isReadable(p))
                    .map(p -> p.getFileName().toString())
                    .sorted()
                    .collect(Collectors.toList());
        }
    }

    public static ComputerConfig createConfiguration(String computerName) throws IOException {
        Path configDirectory = configBasePath.resolve(DIR_CONFIG);
        Files.createDirectories(configDirectory);
        Path configPath = configDirectory.resolve(encodeToFileName(computerName) + ".toml");
        return ComputerConfig.create(computerName, configPath);
    }

    public static void removeConfiguration(String computerName) throws IOException {
        Path configPath = configBasePath.resolve(DIR_CONFIG).resolve(encodeToFileName(computerName) + ".toml");
        Files.deleteIfExists(configPath);
    }

    public static void renameConfiguration(ComputerConfig originalConfiguration, String newName) throws IOException {
        try (ComputerConfig newConfig = createConfiguration(newName)) {
            originalConfiguration.copyTo(newConfig);
            originalConfiguration.close();
            removeConfiguration(originalConfiguration.getName());
        }
    }

    private static String encodeToFileName(String name) {
        return name.replaceAll("\\W+", "");
    }

    private static Path normalize(Path path) {
        return Objects.requireNonNull(path).toAbsolutePath().normalize();
    }

    private static Path defaultBasePath() {
        return Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
    }
}
