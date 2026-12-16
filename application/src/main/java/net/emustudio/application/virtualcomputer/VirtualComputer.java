/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.virtualcomputer.PluginLoader.LoadedPlugin;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Plugins of one computer configuration: constructs, initializes, connects and destroys them.
 */
public class VirtualComputer implements PluginConnections, AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(VirtualComputer.class);
    private static final List<PLUGIN_TYPE> INITIALIZATION_ORDER =
            List.of(PLUGIN_TYPE.COMPILER, PLUGIN_TYPE.MEMORY, PLUGIN_TYPE.CPU, PLUGIN_TYPE.DEVICE);

    private final ComputerConfig computerConfig;
    private final Map<Long, PluginMeta> plugins;
    private final AutoCloseable pluginClassLoader;
    private boolean closed;

    public VirtualComputer(ComputerConfig computerConfig, Map<Long, PluginMeta> plugins) {
        this(computerConfig, plugins, null);
    }

    VirtualComputer(ComputerConfig computerConfig, Map<Long, PluginMeta> plugins, AutoCloseable pluginClassLoader) {
        this.computerConfig = Objects.requireNonNull(computerConfig);
        this.plugins = new LinkedHashMap<>(plugins);
        this.pluginClassLoader = pluginClassLoader;
    }

    /**
     * Loads the configured plugin files and constructs each plugin with the given application API.
     */
    public static VirtualComputer create(ComputerConfig computerConfig, AppSettings appSettings, ApplicationApi api)
            throws IOException, InvalidPluginException {
        List<PluginConfig> configs = Stream.of(computerConfig.getCompiler(), computerConfig.getCPU(),
                computerConfig.getMemory()).flatMap(Optional::stream).collect(Collectors.toList());
        configs.addAll(computerConfig.getDevices());
        List<File> files = configs.stream().map(config -> config.getPluginPath().toFile()).collect(Collectors.toList());
        LOGGER.debug("Loading plugin files: {}", files);

        PluginLoader.LoadResult loaded = new PluginLoader().loadPlugins(files);
        try {
            return new VirtualComputer(computerConfig, constructPlugins(loaded.getPlugins(), configs, api, appSettings,
                    computerConfig::save, computerConfig::getOverriddenSettings), loaded);
        } catch (InvalidPluginException | RuntimeException | Error failure) {
            run(loaded, suppressedBy(failure));
            throw failure;
        }
    }

    // package-private for testing
    static Map<Long, PluginMeta> constructPlugins(Map<File, LoadedPlugin> loadedPlugins, List<PluginConfig> configs,
                                                  ApplicationApi api, AppSettings appSettings, Runnable save,
                                                  Function<PluginConfig, Set<String>> overrides)
            throws InvalidPluginException {
        Map<Long, PluginMeta> plugins = new LinkedHashMap<>();
        try {
            for (PluginConfig config : configs) {
                LoadedPlugin loaded = loadedPlugins.get(config.getPluginPath().toFile());
                if (loaded == null) {
                    throw new InvalidPluginException("Missing loaded plugin class for " + config.getPluginPath());
                }
                if (loaded.descriptor != null && loaded.descriptor.type() != config.getPluginType()) {
                    throw new InvalidPluginException(config.getPluginFile() + " declares " + loaded.descriptor.type()
                            + " but the computer config uses it as " + config.getPluginType());
                }
                Class<? extends Plugin> expected = PluginLoader.pluginInterface(config.getPluginType());
                if (!expected.isAssignableFrom(loaded.rootClass)) {
                    throw new InvalidPluginException(
                            "Plugin " + config.getPluginName() + " does not implement " + expected.getName());
                }
                PluginSettings settings = new PluginSettingsImpl(config.getPluginSettings(), appSettings, save,
                        overrides.apply(config), config.getPluginName());
                long pluginId = plugins.size() + 1L; // 0 is reserved for emuStudio
                Plugin instance = createPluginInstance(pluginId, loaded.rootClass, api, settings);
                plugins.put(pluginId, new PluginMeta(settings, instance, config, loaded.descriptor));
            }
            return plugins;
        } catch (InvalidPluginException | RuntimeException | Error failure) {
            destroyInReverse(plugins.values().stream().map(meta -> meta.pluginInstance), suppressedBy(failure));
            throw failure;
        }
    }

    // package-private for testing
    static Plugin createPluginInstance(long pluginId, Class<? extends Plugin> mainClass, ApplicationApi api,
                                       PluginSettings settings) throws InvalidPluginException {
        Objects.requireNonNull(mainClass);
        Objects.requireNonNull(api);
        try {
            return PluginLoader.pluginConstructor(mainClass).newInstance(pluginId, api, settings);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            String detail = cause.getMessage();
            throw new InvalidPluginException("Failed to construct plug-in " + mainClass.getName()
                    + (detail == null ? "" : ": " + detail), cause);
        } catch (Exception | NoClassDefFoundError e) {
            throw new InvalidPluginException("Plug-in main class does not have proper constructor", e);
        }
    }

    private static void destroyInReverse(Stream<Plugin> plugins, Consumer<Throwable> failures) {
        List<Plugin> reversed = plugins.collect(Collectors.toCollection(ArrayList::new));
        Collections.reverse(reversed);
        reversed.forEach(plugin -> run(plugin::destroy, failures));
    }

    private static void run(AutoCloseable action, Consumer<Throwable> failures) {
        try {
            action.close();
        } catch (Throwable failure) {
            failures.accept(failure);
        }
    }

    private static Consumer<Throwable> suppressedBy(Throwable failure) {
        return problem -> {
            if (problem != failure) failure.addSuppressed(problem);
        };
    }

    /**
     * Connects the plugins to the context pool and initializes them: compiler, memory, CPU, then devices.
     */
    public void initialize(ContextPoolImpl contextPool) throws PluginInitializationException {
        contextPool.setComputer(this);
        for (Plugin plugin : inInitializationOrder()) {
            plugin.initialize();
        }
    }

    public ComputerConfig getComputerConfig() {
        return computerConfig;
    }

    public Optional<Compiler> getCompiler() {
        return pluginsOfType(PLUGIN_TYPE.COMPILER).map(Compiler.class::cast).findFirst();
    }

    public Optional<CPU> getCPU() {
        return pluginsOfType(PLUGIN_TYPE.CPU).map(CPU.class::cast).findFirst();
    }

    public Optional<Memory> getMemory() {
        return pluginsOfType(PLUGIN_TYPE.MEMORY).map(Memory.class::cast).findFirst();
    }

    public List<Device> getDevices() {
        return pluginsOfType(PLUGIN_TYPE.DEVICE).map(Device.class::cast).collect(Collectors.toList());
    }

    public long pluginId(Plugin plugin) {
        return plugins.entrySet().stream()
                .filter(entry -> entry.getValue().pluginInstance == plugin)
                .mapToLong(Map.Entry::getKey)
                .findFirst().orElseThrow();
    }

    public Optional<PluginDescriptor> getPluginDescriptor(Plugin plugin) {
        return plugins.values().stream().filter(meta -> meta.pluginInstance == plugin)
                .map(meta -> meta.descriptor).filter(Objects::nonNull).findFirst();
    }

    public Optional<PluginDescriptor> getPluginDescriptorByConfigId(String configId) {
        return plugins.values().stream().filter(meta -> configId.equals(meta.pluginConfig.getPluginId()))
                .map(meta -> meta.descriptor).filter(Objects::nonNull).findFirst();
    }

    @Override
    public Optional<String> findPluginName(long pluginId) {
        return Optional.ofNullable(plugins.get(pluginId))
                .map(plugin -> plugin.pluginConfig.getPluginName() + " #" + pluginId);
    }

    @Override
    public boolean isConnected(long pluginA, long pluginB) {
        PluginMeta from = plugins.get(pluginA);
        PluginMeta to = plugins.get(pluginB);
        if (from == null || to == null) return false;
        String fst = from.pluginConfig.getPluginId();
        String snd = to.pluginConfig.getPluginId();
        return computerConfig.getConnections().stream()
                .anyMatch(connection -> connection.allowsOrdinaryLookup(fst, snd));
    }

    @Override
    public List<Port> findConnectedPorts(long requester, String localPort) {
        PluginMeta consumer = plugins.get(requester);
        if (consumer == null) return List.of();
        String configId = consumer.pluginConfig.getPluginId();
        return computerConfig.getConnections().stream()
                .flatMap(connection -> connection.connectedPort(configId, localPort).stream())
                .flatMap(endpoint -> plugins.entrySet().stream()
                        .filter(entry -> entry.getValue().pluginConfig.getPluginId().equals(endpoint.pluginId))
                        .map(entry -> new Port(entry.getKey(), endpoint.portId)))
                .collect(Collectors.toList());
    }

    public void validateOverrides() {
        for (PluginMeta plugin : plugins.values()) {
            if (plugin.pluginSettings instanceof PluginSettingsImpl) {
                ((PluginSettingsImpl) plugin.pluginSettings).validateOverrides();
            }
        }
    }

    @Override
    public void close() {
        closeAndReportFailures().forEach(failure -> LOGGER.error("Could not close virtual computer", failure));
    }

    /**
     * Destroys plugins in reverse initialization order, then releases plugin classes and the configuration.
     */
    public synchronized List<Throwable> closeAndReportFailures() {
        if (closed) return List.of();
        closed = true;
        List<Throwable> failures = new ArrayList<>();
        destroyInReverse(inInitializationOrder().stream(), failures::add);
        if (pluginClassLoader != null) run(pluginClassLoader, failures::add);
        run(computerConfig::close, failures::add);
        return failures;
    }

    private Stream<Plugin> pluginsOfType(PLUGIN_TYPE type) {
        return plugins.values().stream()
                .filter(meta -> meta.pluginConfig.getPluginType() == type)
                .map(meta -> meta.pluginInstance);
    }

    private List<Plugin> inInitializationOrder() {
        return INITIALIZATION_ORDER.stream().flatMap(this::pluginsOfType).collect(Collectors.toList());
    }

    static final class PluginMeta {
        final PluginSettings pluginSettings;
        final Plugin pluginInstance;
        final PluginConfig pluginConfig;
        final PluginDescriptor descriptor;

        PluginMeta(PluginSettings pluginSettings, Plugin pluginInstance, PluginConfig pluginConfig,
                   PluginDescriptor descriptor) {
            this.pluginSettings = Objects.requireNonNull(pluginSettings);
            this.pluginInstance = Objects.requireNonNull(pluginInstance);
            this.pluginConfig = Objects.requireNonNull(pluginConfig);
            this.descriptor = descriptor;
        }
    }
}
