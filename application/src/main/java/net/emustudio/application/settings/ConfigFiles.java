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

import net.emustudio.emulib.plugin.PluginDescriptor;
import net.jcip.annotations.NotThreadSafe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@NotThreadSafe
public class ConfigFiles {
    private final static String DIR_CONFIG = "config";
    private final static String DIR_CPU = "cpu";
    private final static String DIR_COMPILER = "compiler";
    private final static String DIR_MEMORY = "memory";
    private final static String DIR_DEVICE = "device";

    private final static Map<PluginDescriptor.Type, String> PLUGIN_SUBDIRS = Map.of(
            PluginDescriptor.Type.COMPILER, DIR_COMPILER,
            PluginDescriptor.Type.CPU, DIR_CPU,
            PluginDescriptor.Type.MEMORY, DIR_MEMORY,
            PluginDescriptor.Type.DEVICE, DIR_DEVICE
    );
    private static final Path basePath = Path.of(System.getProperty("user.dir"));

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
        return loadConfigurations(basePath);
    }

    public static List<ComputerConfig> loadConfigurations(Path basePath) throws IOException {
        if (!Files.exists(basePath.resolve(DIR_CONFIG))) {
            return Collections.emptyList();
        }
        try (Stream<Path> configFiles = Files.list(basePath.resolve(DIR_CONFIG))) {
            return configFiles
                    .filter(p -> !Files.isDirectory(p) && Files.isReadable(p))
                    .flatMap(p -> {
                        try {
                            return Stream.of(ComputerConfig.load(p));
                        } catch (Exception e) {
                            return Stream.empty();
                        }
                    })
                    .filter(c -> c.getName() != null)
                    .sorted(Comparator.comparing(ComputerConfig::getName))
                    .collect(Collectors.toList());
        }
    }

    public static Path getAbsolutePluginPath(String relativePluginPath, PluginDescriptor.Type pluginType) {
        Path basicPath = Path.of(relativePluginPath);
        if (basicPath.isAbsolute()) {
            return basicPath;
        } else {
            return getPluginDirectory(pluginType).resolve(relativePluginPath);
        }
    }

    public static Path getPluginDirectory(PluginDescriptor.Type pluginType) {
        return basePath.resolve(PLUGIN_SUBDIRS.get(pluginType));
    }

    public static ComputerConfig createConfiguration(String computerName) throws IOException {
        Path configPath = basePath.resolve(DIR_CONFIG).resolve(encodeToFileName(computerName) + ".toml");
        return ComputerConfig.create(computerName, configPath);
    }

    public static void removeConfiguration(String computerName) throws IOException {
        Path configPath = basePath.resolve(DIR_CONFIG).resolve(encodeToFileName(computerName) + ".toml");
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
}
