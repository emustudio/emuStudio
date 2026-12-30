/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
    private final static String DIR_DEBUGGER = "debugger";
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

    private static volatile Path configBasePath = getDefaultBasePath();
    private static volatile Path pluginsBasePath = getDefaultBasePath();

    /**
     * Launchers set it to the installation; without them it is the working directory.
     */
    public static Path getDefaultBasePath() {
        return Path.of(System.getProperty("emustudio.home", System.getProperty("user.dir"))).toAbsolutePath();
    }

    /**
     * @return folder "stdlib" of the installation, which assemblers search for included files after other folders
     */
    public static Path getStandardLibraryPath() {
        return getDefaultBasePath().resolve("stdlib");
    }

    /**
     * Sets where to find configurations and plugins.
     *
     * @param configBasePath  directory with emuStudio.toml and the directory "config"
     * @param pluginsBasePath directory with directories of plugin types
     */
    public static void setBasePaths(Path configBasePath, Path pluginsBasePath) {
        ConfigFiles.configBasePath = configBasePath.toAbsolutePath();
        ConfigFiles.pluginsBasePath = pluginsBasePath.toAbsolutePath();
    }

    public static Path getConfigBasePath() {
        return configBasePath;
    }

    public static Optional<ComputerConfig> loadConfiguration(String computerName) throws IOException {
        return loadConfigurations().stream().filter(config -> config.getName().equals(computerName)).findAny();
    }

    public static Optional<ComputerConfig> loadConfiguration(int computerIndex) throws IOException {
        List<ComputerConfig> configurations = loadConfigurations();
        return (computerIndex >= 0 && computerIndex < configurations.size())
                ? Optional.of(configurations.get(computerIndex))
                : Optional.empty();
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
        return pluginsBasePath.resolve(PLUGIN_SUBDIRS.get(pluginType));
    }

    /**
     * Creates a configuration of a new computer. Different computer names can result in the same file name; a number is
     * then added to the file name.
     *
     * @param computerName name of the computer
     * @return the new configuration
     * @throws IOException if the file could not be created
     */
    public static ComputerConfig createConfiguration(String computerName) throws IOException {
        return createConfiguration(configBasePath.resolve(DIR_CONFIG), computerName);
    }

    static ComputerConfig createConfiguration(Path configDir, String computerName) throws IOException {
        Files.createDirectories(configDir);
        Path configPath = configDir.resolve(toFileName(computerName, ""));
        for (int i = 2; Files.exists(configPath); i++) {
            configPath = configDir.resolve(toFileName(computerName, "-" + i));
        }
        Files.deleteIfExists(getDebuggerStatePath(configPath)); // of a computer whose file was deleted by hand
        return ComputerConfig.create(computerName, configPath);
    }

    /**
     * @param configuration configuration of a computer
     * @return file with watches, breakpoints and annotations of the computer; it does not have to exist
     */
    public static Path getDebuggerStatePath(ComputerConfig configuration) {
        return getDebuggerStatePath(configuration.getPath());
    }

    private static Path getDebuggerStatePath(Path configPath) {
        return configPath.resolveSibling(DIR_DEBUGGER).resolve(configPath.getFileName());
    }

    public static void removeConfiguration(ComputerConfig configuration) throws IOException {
        Files.deleteIfExists(configuration.getPath());
        Files.deleteIfExists(getDebuggerStatePath(configuration));
    }

    public static void renameConfiguration(ComputerConfig originalConfiguration, String newName) throws IOException {
        Path originalPath = originalConfiguration.getPath();
        if (originalPath.endsWith(toFileName(newName, ""))) {
            originalConfiguration.setName(newName);
            return;
        }
        try (ComputerConfig newConfig = createConfiguration(originalPath.getParent(), newName)) {
            originalConfiguration.copyTo(newConfig);
            Path debuggerState = getDebuggerStatePath(originalConfiguration);
            if (Files.exists(debuggerState)) {
                Files.move(debuggerState, getDebuggerStatePath(newConfig));
            }
            originalConfiguration.close();
            removeConfiguration(originalConfiguration);
        }
    }

    private static String toFileName(String computerName, String suffix) {
        return computerName.replaceAll("\\W+", "") + suffix + ".toml";
    }
}
