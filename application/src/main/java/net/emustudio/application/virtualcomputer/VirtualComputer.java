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
package net.emustudio.application.virtualcomputer;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Plugins of one computer.
 * <p>
 * {@link #create} constructs all plugins, {@link #initialize()} initializes them in the order compiler, memory, CPU,
 * devices, and {@link #close()} destroys them, even if initialization failed.
 */
public class VirtualComputer implements PluginConnections, AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(VirtualComputer.class);
    private static final List<PluginDescriptor.Type> INITIALIZATION_ORDER = List.of(
            PluginDescriptor.Type.COMPILER, PluginDescriptor.Type.MEMORY, PluginDescriptor.Type.CPU, PluginDescriptor.Type.DEVICE
    );

    private final ComputerConfig computerConfig;
    private final ContextPoolImpl contextPool = new ContextPoolImpl(this);
    private final List<ComputerPlugin> plugins = new ArrayList<>();
    private final List<String> configIds = new ArrayList<>();
    private PluginLoader loader;

    /**
     * Creates services of one plugin.
     */
    @FunctionalInterface
    public interface ApplicationApiFactory {
        ApplicationApi create(long pluginId, PluginDescriptor descriptor, ContextPool contextPool);
    }

    private VirtualComputer(ComputerConfig computerConfig) {
        this.computerConfig = Objects.requireNonNull(computerConfig);
    }

    /**
     * Loads and constructs all plugins of a computer.
     *
     * @param computerConfig computer configuration
     * @param apiFactory     creates services for each plugin
     * @param saveSettings   whether changes of plugin settings are saved to the configuration
     * @return computer with constructed plugins, not initialized yet
     * @throws InvalidPluginException if a plugin cannot be loaded or constructed. Plugins constructed so far are destroyed.
     */
    public static VirtualComputer create(ComputerConfig computerConfig, ApplicationApiFactory apiFactory,
                                         boolean saveSettings) throws InvalidPluginException {
        List<PluginConfig> pluginConfigs = Stream.of(
                computerConfig.getCompiler().stream(),
                computerConfig.getCPU().stream(),
                computerConfig.getMemory().stream(),
                computerConfig.getDevices().stream()
        ).flatMap(s -> s).collect(Collectors.toList());

        VirtualComputer computer = new VirtualComputer(computerConfig);
        try {
            computer.constructPlugins(pluginConfigs, apiFactory, saveSettings);
        } catch (InvalidPluginException | RuntimeException e) {
            computer.destroyPlugins();
            throw e;
        }
        return computer;
    }

    private void constructPlugins(List<PluginConfig> pluginConfigs, ApplicationApiFactory apiFactory,
                                  boolean saveSettings) throws InvalidPluginException {
        pluginConfigs.forEach(config -> configIds.add(config.getPluginId()));
        List<Path> jars = pluginConfigs.stream().map(PluginConfig::getPluginPath).collect(Collectors.toList());
        LOGGER.debug("Loading plugin files: {}", jars);
        loader = PluginLoader.load(jars);

        List<PluginLoader.LoadedPlugin> loaded = loader.getPlugins();
        for (int i = 0; i < loaded.size(); i++) {
            PluginLoader.LoadedPlugin plugin = loaded.get(i);
            PluginConfig pluginConfig = pluginConfigs.get(i);
            PluginDescriptor descriptor = plugin.getDescriptor();
            if (descriptor.getType() != pluginConfig.getPluginType()) {
                throw new InvalidPluginException(
                        "Plugin " + plugin.getJar() + " is of type " + descriptor.getType() + ", but the computer uses it as "
                                + pluginConfig.getPluginType()
                );
            }

            long pluginId = i;
            PluginSettingsImpl settings;
            if (saveSettings) {
                settings = new PluginSettingsImpl(
                        descriptor, pluginConfig.getPluginSettings(), computerConfig, () -> saveSettingsOf(descriptor)
                );
            } else {
                settings = new PluginSettingsImpl(descriptor, Config.copy(pluginConfig.getPluginSettings()));
            }
            settings.getUndeclaredNames().forEach(name -> LOGGER.warn(
                    "Plugin {} does not declare setting '{}'; it is left in the configuration", descriptor.getTitle(), name
            ));
            ContextPool pluginContextPool = contextPool.forPlugin(pluginId, descriptor);
            ApplicationApi api = apiFactory.create(pluginId, descriptor, pluginContextPool);
            try {
                Plugin instance = construct(plugin, pluginId, api, settings);
                plugins.add(new ComputerPlugin(pluginId, pluginConfig, descriptor, instance));
            } finally {
                contextPool.closeRegistration(pluginId);
            }
        }
    }

    private void saveSettingsOf(PluginDescriptor descriptor) {
        try {
            computerConfig.save();
        } catch (RuntimeException e) {
            LOGGER.error("Could not save settings of plugin {}", descriptor.getTitle(), e);
        }
    }

    private static Plugin construct(PluginLoader.LoadedPlugin plugin, long pluginId, ApplicationApi api,
                                    PluginSettings settings) throws InvalidPluginException {
        String name = plugin.getDescriptor().getTitle() + " (" + plugin.getJar() + ")";
        Constructor<? extends Plugin> constructor;
        try {
            constructor = plugin.getPluginClass().getConstructor(long.class, ApplicationApi.class, PluginSettings.class);
        } catch (NoSuchMethodException e) {
            throw new InvalidPluginException(
                    "Plugin " + name + " has no public constructor (long, ApplicationApi, PluginSettings)", e
            );
        }
        try {
            return constructor.newInstance(pluginId, api, settings);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            throw new InvalidPluginException("Plugin " + name + " could not be created: " + cause.getMessage(), cause);
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new InvalidPluginException("Plugin " + name + " could not be created: " + e, e);
        }
    }

    /**
     * Initializes plugins in the order compiler, memory, CPU, devices.
     *
     * @throws PluginInitializationException if a plugin cannot work; the computer must be closed then
     */
    public void initialize() throws PluginInitializationException {
        for (PluginDescriptor.Type type : INITIALIZATION_ORDER) {
            for (ComputerPlugin plugin : getPlugins(type)) {
                plugin.getInstance().initialize();
            }
        }
    }

    public ComputerConfig getComputerConfig() {
        return computerConfig;
    }

    public ContextPoolImpl getContextPool() {
        return contextPool;
    }

    public List<ComputerPlugin> getPlugins() {
        return Collections.unmodifiableList(plugins);
    }

    public List<ComputerPlugin> getPlugins(PluginDescriptor.Type type) {
        return plugins.stream().filter(p -> p.getDescriptor().getType() == type).collect(Collectors.toList());
    }

    public Optional<Compiler> getCompiler() {
        return getPlugins(PluginDescriptor.Type.COMPILER).stream().map(p -> (Compiler) p.getInstance()).findFirst();
    }

    public Optional<CPU> getCPU() {
        return getPlugins(PluginDescriptor.Type.CPU).stream().map(p -> (CPU) p.getInstance()).findFirst();
    }

    public Optional<Memory> getMemory() {
        return getPlugins(PluginDescriptor.Type.MEMORY).stream().map(p -> (Memory) p.getInstance()).findFirst();
    }

    public List<Device> getDevices() {
        return getPlugins(PluginDescriptor.Type.DEVICE).stream()
                .map(p -> (Device) p.getInstance())
                .collect(Collectors.toList());
    }

    /**
     * Finds a context which a plugin of this computer registered.
     *
     * @param plugin plugin instance
     * @param type   type of the context or its super-type
     * @param <T>    type of the context
     * @return the first registered context of the type
     */
    public <T> Optional<T> findContext(Plugin plugin, Class<T> type) {
        return plugins.stream()
                .filter(p -> p.getInstance() == plugin)
                .findFirst()
                .flatMap(p -> contextPool.findRegistered(p.getId(), type));
    }

    @Override
    public boolean isConnected(long pluginA, long pluginB) {
        String fst = configIds.get((int) pluginA);
        String snd = configIds.get((int) pluginB);
        return computerConfig.getConnections().stream().anyMatch(connection -> {
            boolean oneWay = connection.getFromPluginId().equals(fst) && connection.getToPluginId().equals(snd);
            boolean otherWay = connection.getFromPluginId().equals(snd) && connection.getToPluginId().equals(fst);
            return oneWay || (connection.isBidirectional() && otherWay);
        });
    }

    /**
     * Destroys all plugins, devices first, and closes the configuration.
     */
    @Override
    public void close() {
        destroyPlugins();
        computerConfig.close();
    }

    private void destroyPlugins() {
        List<ComputerPlugin> reversed = new ArrayList<>(plugins);
        reversed.sort(Comparator.comparing(p -> INITIALIZATION_ORDER.indexOf(p.getDescriptor().getType())));
        Collections.reverse(reversed);
        for (ComputerPlugin plugin : reversed) {
            try {
                plugin.getInstance().destroy();
            } catch (RuntimeException | LinkageError e) {
                LOGGER.error("Could not destroy plugin {}", plugin.getDescriptor().getTitle(), e);
            }
        }
        plugins.clear();
        if (loader != null) {
            try {
                loader.close();
            } catch (IOException e) {
                LOGGER.warn("Could not close plugin class loader", e);
            }
            loader = null;
        }
    }

    public static final class ComputerPlugin {
        private final long id;
        private final PluginConfig config;
        private final PluginDescriptor descriptor;
        private final Plugin instance;

        ComputerPlugin(long id, PluginConfig config, PluginDescriptor descriptor, Plugin instance) {
            this.id = id;
            this.config = Objects.requireNonNull(config);
            this.descriptor = Objects.requireNonNull(descriptor);
            this.instance = Objects.requireNonNull(instance);
        }

        public long getId() {
            return id;
        }

        public PluginConfig getConfig() {
            return config;
        }

        public PluginDescriptor getDescriptor() {
            return descriptor;
        }

        public Plugin getInstance() {
            return instance;
        }
    }
}
