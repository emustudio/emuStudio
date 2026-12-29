/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.settings.WindowOptions;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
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
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Plugins of one computer.
 * <p>
 * {@link #create} constructs all plugins, {@link #initialize()} initializes them in the order compiler, memory, CPU,
 * devices, and {@link #close()} destroys them. If a plugin fails, all plugins constructed so far are destroyed.
 */
public class VirtualComputer implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(VirtualComputer.class);
    private static final List<PluginDescriptor.Type> INITIALIZATION_ORDER = List.of(
            PluginDescriptor.Type.COMPILER, PluginDescriptor.Type.MEMORY, PluginDescriptor.Type.CPU, PluginDescriptor.Type.DEVICE
    );

    private final ComputerConfig computerConfig;
    private final RunMode runMode;
    private final Wiring<Long> wiring;
    private final ContextPoolImpl contextPool;
    private final List<ComputerPlugin> plugins = new ArrayList<>();
    private final List<Runnable> beforeDestroy = new ArrayList<>();
    private PluginLoader loader;

    /**
     * Creates services of one plugin.
     */
    @FunctionalInterface
    public interface ApplicationApiFactory {
        ApplicationApi create(long pluginId, PluginDescriptor descriptor, ContextPool contextPool,
                              WindowOptions windowOptions);
    }

    /**
     * Loads classes of plugin JARs.
     */
    @FunctionalInterface
    interface PluginClasses {
        PluginLoader load(List<Path> jars) throws InvalidPluginException;
    }

    private VirtualComputer(ComputerConfig computerConfig, RunMode runMode, Wiring<Long> wiring) {
        this.computerConfig = Objects.requireNonNull(computerConfig);
        this.runMode = Objects.requireNonNull(runMode);
        this.wiring = Objects.requireNonNull(wiring);
        this.contextPool = new ContextPoolImpl(wiring);
    }

    /**
     * Loads and constructs all plugins of a computer.
     *
     * @param computerConfig computer configuration
     * @param apiFactory     creates services for each plugin
     * @param runMode        run mode; in automation, changes of plugin settings are not saved
     * @return computer with constructed plugins, not initialized yet
     * @throws InvalidPluginException if a connection has an invalid context ID, or if a plugin cannot be loaded or
     *                                constructed. Plugins constructed so far are destroyed.
     */
    public static VirtualComputer create(ComputerConfig computerConfig, ApplicationApiFactory apiFactory,
                                         RunMode runMode) throws InvalidPluginException {
        return create(computerConfig, apiFactory, runMode, PluginLoader::load);
    }

    static VirtualComputer create(ComputerConfig computerConfig, ApplicationApiFactory apiFactory, RunMode runMode,
                                  PluginClasses pluginClasses) throws InvalidPluginException {
        List<PluginConfig> pluginConfigs = pluginConfigs(computerConfig);
        Wiring<Long> wiring = wiring(pluginConfigs, computerConfig.getConnections());

        VirtualComputer computer = new VirtualComputer(computerConfig, runMode, wiring);
        try {
            computer.constructPlugins(pluginConfigs, apiFactory, pluginClasses);
        } catch (InvalidPluginException | RuntimeException e) {
            computer.destroyPlugins();
            throw e;
        }
        return computer;
    }

    /**
     * @return configurations of the plugins in the order of their plugin IDs
     */
    static List<PluginConfig> pluginConfigs(ComputerConfig computerConfig) {
        return Stream.of(
                computerConfig.getCompiler().stream(),
                computerConfig.getCPU().stream(),
                computerConfig.getMemory().stream(),
                computerConfig.getDevices().stream()
        ).flatMap(s -> s).collect(Collectors.toList());
    }

    /**
     * @param pluginConfigs configurations of the plugins in the order of their plugin IDs
     * @param connections   connections of the plugins
     * @return connections between plugin IDs
     * @throws InvalidPluginException if a connection has an invalid context ID
     */
    static Wiring<Long> wiring(List<PluginConfig> pluginConfigs,
                               List<PluginConnection> connections) throws InvalidPluginException {
        Map<String, Long> pluginIds = new HashMap<>();
        for (int i = 0; i < pluginConfigs.size(); i++) {
            pluginIds.put(pluginConfigs.get(i).getPluginId(), (long) i);
        }
        List<Wiring.Link<Long>> links = new ArrayList<>();
        for (PluginConnection connection : connections) {
            Long from = pluginIds.get(connection.getFromPluginId());
            Long to = pluginIds.get(connection.getToPluginId());
            if (from == null || to == null) {
                LOGGER.warn(
                        "Ignoring connection from {} to {}: the computer has no such plugin",
                        connection.getFromPluginId(), connection.getToPluginId()
                );
                continue;
            }
            try {
                links.add(new Wiring.Link<>(
                        from, connection.getFromPort(), to, connection.getToPort(), connection.isBidirectional()
                ));
            } catch (IllegalArgumentException e) {
                throw new InvalidPluginException(
                        "Connection from " + pluginConfigs.get(from.intValue()).getPluginName() + " to "
                                + pluginConfigs.get(to.intValue()).getPluginName() + " is not valid: " + e.getMessage(), e
                );
            }
        }
        return new Wiring<>(links);
    }

    private void constructPlugins(List<PluginConfig> pluginConfigs, ApplicationApiFactory apiFactory,
                                  PluginClasses pluginClasses) throws InvalidPluginException {
        List<Path> jars = pluginConfigs.stream().map(PluginConfig::getPluginPath).collect(Collectors.toList());
        LOGGER.debug("Loading plugin files: {}", jars);
        loader = pluginClasses.load(jars);

        List<PluginLoader.LoadedPlugin> loaded = loader.getPlugins();
        for (int pluginId = 0; pluginId < loaded.size(); pluginId++) {
            PluginLoader.LoadedPlugin plugin = loaded.get(pluginId);
            PluginConfig pluginConfig = pluginConfigs.get(pluginId);
            PluginDescriptor descriptor = plugin.getDescriptor();
            if (descriptor.getType() != pluginConfig.getPluginType()) {
                throw new InvalidPluginException(
                        "Plugin " + plugin.getJar() + " is of type " + descriptor.getType() + ", but the computer uses it as "
                                + pluginConfig.getPluginType()
                );
            }

            PluginSettingsImpl settings;
            WindowOptions windowOptions;
            if (!runMode.isAutomation()) {
                settings = new PluginSettingsImpl(
                        descriptor, pluginConfig.getPluginSettings(), computerConfig, () -> saveSettingsOf(descriptor)
                );
                windowOptions = new WindowOptions(
                        pluginConfig.getConfig(), computerConfig, () -> saveSettingsOf(descriptor)
                );
            } else {
                settings = new PluginSettingsImpl(descriptor, Config.copy(pluginConfig.getPluginSettings()));
                windowOptions = new WindowOptions(Config.copy(pluginConfig.getConfig()));
            }
            settings.getUndeclaredNames().forEach(name -> LOGGER.warn(
                    "Plugin {} does not declare setting '{}'; it is left in the configuration", descriptor.getTitle(), name
            ));
            ContextPool pluginContextPool = contextPool.forPlugin(pluginId, descriptor);
            ApplicationApi api = apiFactory.create(pluginId, descriptor, pluginContextPool, windowOptions);
            try {
                Plugin instance = construct(plugin, pluginId, api, settings);
                plugins.add(new ComputerPlugin(pluginId, pluginConfig, descriptor, windowOptions, instance));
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
            throw new InvalidPluginException("Plugin " + name + " could not be created: " + reason(cause), cause);
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new InvalidPluginException("Plugin " + name + " could not be created: " + e, e);
        }
    }

    private static String reason(Throwable e) {
        return (e.getMessage() != null) ? e.getMessage() : e.toString();
    }

    /**
     * Initializes plugins in the order compiler, memory, CPU, devices. In automation, it first checks that all plugins
     * support it.
     *
     * @throws PluginInitializationException if automation is not supported by some plugins, which the message lists, or
     *                                       if a plugin cannot work. All plugins are destroyed then.
     */
    public void initialize() throws PluginInitializationException {
        initialize(plugin -> {
        });
    }

    /**
     * Initializes plugins as {@link #initialize()} does.
     *
     * @param initialized called after each plugin is initialized, before the next one is
     * @throws PluginInitializationException as {@link #initialize()}
     */
    public void initialize(Consumer<ComputerPlugin> initialized) throws PluginInitializationException {
        try {
            if (runMode.isAutomation()) {
                requireAutomationSupport();
            }
            for (PluginDescriptor.Type type : INITIALIZATION_ORDER) {
                for (ComputerPlugin plugin : getPlugins(type)) {
                    initialize(plugin);
                    initialized.accept(plugin);
                }
            }
        } catch (PluginInitializationException | RuntimeException e) {
            destroyPlugins();
            throw e;
        }
    }

    private void requireAutomationSupport() throws PluginInitializationException {
        List<String> refusing = plugins.stream()
                .filter(plugin -> !plugin.getInstance().isAutomationSupported())
                .map(plugin -> plugin.getDescriptor().getTitle())
                .collect(Collectors.toList());
        if (!refusing.isEmpty()) {
            throw new PluginInitializationException("Automation is not supported by: " + String.join(", ", refusing));
        }
    }

    private static void initialize(ComputerPlugin plugin) throws PluginInitializationException {
        try {
            plugin.getInstance().initialize();
        } catch (PluginInitializationException | RuntimeException | LinkageError e) {
            throw new PluginInitializationException(
                    "Plugin " + plugin.getDescriptor().getTitle() + " could not be initialized: " + reason(e), e
            );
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

    /**
     * Tells whether a plugin can look up contexts of another plugin.
     *
     * @param pluginId plugin ID of the plugin which looks up
     * @param otherId  plugin ID of the other plugin
     * @return true if a connection leads from the plugin to the other one
     */
    public boolean isConnected(long pluginId, long otherId) {
        return wiring.sees(pluginId, otherId);
    }

    /**
     * Adds an action which runs before plugins are destroyed, e.g. closing their windows.
     *
     * @param action action; a failure is logged
     */
    public void beforeDestroy(Runnable action) {
        beforeDestroy.add(Objects.requireNonNull(action));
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
        if (!plugins.isEmpty()) {
            for (Runnable action : beforeDestroy) {
                try {
                    action.run();
                } catch (RuntimeException e) {
                    LOGGER.error("Could not prepare destroying of plugins", e);
                }
            }
        }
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
        private final WindowOptions windowOptions;
        private final Plugin instance;

        ComputerPlugin(long id, PluginConfig config, PluginDescriptor descriptor, WindowOptions windowOptions,
                       Plugin instance) {
            this.id = id;
            this.config = Objects.requireNonNull(config);
            this.descriptor = Objects.requireNonNull(descriptor);
            this.windowOptions = Objects.requireNonNull(windowOptions);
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

        /**
         * @return true if the plugin has a window which the user can open
         */
        public boolean hasWindow() {
            return (instance instanceof Memory && ((Memory) instance).isGuiSupported())
                    || (instance instanceof Device && ((Device) instance).isGuiSupported());
        }

        /**
         * @return options of the plugin window; a change takes effect at once
         */
        public WindowOptions getWindowOptions() {
            return windowOptions;
        }

        public Plugin getInstance() {
            return instance;
        }
    }
}
