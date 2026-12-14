/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.virtualcomputer.PluginLoader.LoadedPlugin;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class VirtualComputer implements PluginConnections, AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(VirtualComputer.class);
    private static final List<PLUGIN_TYPE> INITIALIZATION_ORDER =
            List.of(PLUGIN_TYPE.COMPILER, PLUGIN_TYPE.MEMORY, PLUGIN_TYPE.CPU, PLUGIN_TYPE.DEVICE);

    private final ComputerConfig computerConfig;
    private final AutoCloseable pluginClassLoader;

    private final Map<Long, PluginMeta> pluginsById = new HashMap<>();
    private final Map<PLUGIN_TYPE, List<Plugin>> pluginsByType = new EnumMap<>(PLUGIN_TYPE.class);
    private final MemoryAnnotations annotations = new MemoryAnnotations();
    private volatile boolean destroyed;
    private CompletableFuture<Void> compilationFinished = CompletableFuture.completedFuture(null);
    private ApplicationApi applicationApi;
    private MemoryContext<?> inspectionMemory;
    private List<CompilerContext<?>> compilerContexts = List.of();
    private DebuggerSession debugger;
    private volatile EmulationController execution;

    public VirtualComputer(ComputerConfig computerConfig, Map<Long, PluginMeta> plugins) {
        this(computerConfig, plugins, null);
    }

    public VirtualComputer(ComputerConfig computerConfig, Map<Long, PluginMeta> plugins, AutoCloseable pluginClassLoader) {
        this(computerConfig, pluginClassLoader);
        addPlugins(plugins);
    }

    private VirtualComputer(ComputerConfig computerConfig, AutoCloseable pluginClassLoader) {
        this.computerConfig = Objects.requireNonNull(computerConfig);
        this.pluginClassLoader = pluginClassLoader;
    }

    private void addPlugins(Map<Long, PluginMeta> plugins) {
        plugins.forEach((pluginId, pluginMeta) -> {
            pluginsById.put(pluginId, pluginMeta);

            PLUGIN_TYPE pluginType = pluginMeta.pluginConfig.getPluginType();
            pluginsByType.computeIfAbsent(pluginType, type -> new ArrayList<>()).add(pluginMeta.pluginInstance);
        });
    }

    public static VirtualComputer create(ComputerConfig computerConfig, AppSettings appSettings,
                                         ContextPool contextPool, Dialogs dialogs, GUI gui)
            throws IOException, InvalidPluginException {
        List<PluginConfig> pluginConfigs = Stream.of(
                        computerConfig.getCompiler(),
                        computerConfig.getCPU(),
                        computerConfig.getMemory()
                ).flatMap(Optional::stream)
                .collect(Collectors.toList());
        pluginConfigs.addAll(computerConfig.getDevices());

        List<File> filesToLoad = pluginConfigs.stream()
                .map(c -> c.getPluginPath().toFile())
                .collect(Collectors.toList());

        LOGGER.debug("Loading plugin files: {}", filesToLoad);

        PluginLoader.LoadResult loadResult = new PluginLoader().loadPlugins(filesToLoad);
        Map<Long, PluginMeta> plugins = Map.of();

        try {
            var loaded = loadResult.getPlugins();
            for (PluginConfig config : pluginConfigs) {
                var descriptor = loaded.get(config.getPluginPath().toFile()).descriptor;
                if (descriptor.type() != config.getPluginType()) {
                    throw new InvalidPluginException(config.getPluginFile() + " declares " + descriptor.type()
                            + " but the computer config uses it as " + config.getPluginType());
                }
            }
            VirtualComputer computer = new VirtualComputer(computerConfig, loadResult);
            computer.applicationApi = new ApplicationApiImpl(contextPool, dialogs, gui, computer);
            plugins = constructPlugins(
                    loaded, pluginConfigs, computer.applicationApi, appSettings, computerConfig::save,
                    computerConfig::getOverriddenSettings
            );
            computer.addPlugins(plugins);
            return computer;
        } catch (InvalidPluginException | RuntimeException | Error failure) {
            destroyPlugins(plugins.values());
            closeAfterFailure(loadResult, failure);
            throw failure;
        }
    }

    // package-private for testing
    static Map<Long, PluginMeta> constructPlugins(
            Map<File, LoadedPlugin> loadedPlugins,
            List<PluginConfig> pluginConfigs,
            ApplicationApi applicationApi,
            AppSettings appSettings,
            Runnable save
    ) throws InvalidPluginException {
        return constructPlugins(loadedPlugins, pluginConfigs, applicationApi, appSettings, save, plugin -> Set.of());
    }

    private static Map<Long, PluginMeta> constructPlugins(
            Map<File, LoadedPlugin> loadedPlugins,
            List<PluginConfig> pluginConfigs,
            ApplicationApi applicationApi,
            AppSettings appSettings,
            Runnable save,
            Function<PluginConfig, Set<String>> overrides
    ) throws InvalidPluginException {
        long pluginFileCount = pluginConfigs.stream().map(c -> c.getPluginPath().toFile()).distinct().count();
        if (loadedPlugins.size() != pluginFileCount) {
            throw new InvalidPluginException("Plugin class count does not match plugin configuration count");
        }

        Map<Long, PluginMeta> plugins = new LinkedHashMap<>();
        long nextPluginId = 1; // 0 is reserved for emuStudio

        try {
            for (PluginConfig pluginConfig : pluginConfigs) {
                LoadedPlugin loaded = loadedPlugins.get(pluginConfig.getPluginPath().toFile());
                if (loaded == null) {
                    throw new InvalidPluginException("Missing loaded plugin class for " + pluginConfig.getPluginPath());
                }
                PluginSettings pluginSettings = new PluginSettingsImpl(
                        pluginConfig.getPluginSettings(), appSettings, save, overrides.apply(pluginConfig),
                        pluginConfig.getPluginName()
                );

                Class<? extends Plugin> expected = PluginLoader.pluginInterface(pluginConfig.getPluginType());
                if (!expected.isAssignableFrom(loaded.rootClass)) {
                    throw new InvalidPluginException(
                            "Plugin " + pluginConfig.getPluginName() + " does not implement " + expected.getName()
                    );
                }

                long pluginId = nextPluginId++;
                Plugin instance = createPluginInstance(pluginId, loaded.rootClass, applicationApi, pluginSettings);
                plugins.put(pluginId, new PluginMeta(pluginSettings, instance, pluginConfig, loaded.descriptor));
            }
        } catch (InvalidPluginException | RuntimeException | Error failure) {
            destroyPlugins(plugins.values());
            throw failure;
        }

        return plugins;
    }

    // package-private for testing
    static Plugin createPluginInstance(long pluginID, Class<? extends Plugin> mainClass, ApplicationApi applicationApi,
                                               PluginSettings pluginSettings) throws InvalidPluginException {
        Objects.requireNonNull(mainClass);
        Objects.requireNonNull(applicationApi);

        try {
            return PluginLoader.pluginConstructor(mainClass).newInstance(pluginID, applicationApi, pluginSettings);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            String detail = cause.getMessage();
            throw new InvalidPluginException("Failed to construct plug-in " + mainClass.getName()
                    + (detail == null ? "" : ": " + detail), cause);
        } catch (Exception | NoClassDefFoundError e) {
            throw new InvalidPluginException("Plug-in main class does not have proper constructor", e);
        }
    }

    public ComputerConfig getComputerConfig() {
        return computerConfig;
    }

    public Optional<PluginDescriptor> getPluginDescriptor(Plugin plugin) {
        return pluginsById.values().stream().filter(meta -> meta.pluginInstance == plugin)
                .map(meta -> meta.descriptor).filter(Objects::nonNull).findFirst();
    }

    public Optional<PluginDescriptor> getPluginDescriptorByConfigId(String configId) {
        return pluginsById.values().stream().filter(meta -> configId.equals(meta.pluginConfig.getPluginId()))
                .map(meta -> meta.descriptor).filter(Objects::nonNull).findFirst();
    }

    public void initialize(ContextPoolImpl contextPool) throws PluginInitializationException {
        EmulationController controller = null;
        try {
            contextPool.setComputer(this);

            String connections;
            try (var report = contextPool.recordStartupConnections(this::pluginName)) {
                for (PLUGIN_TYPE type : INITIALIZATION_ORDER) {
                    for (Plugin plugin : pluginsOfType(type)) {
                        plugin.initialize();
                    }
                }
                compilerContexts = getCompiler().stream()
                        .flatMap(compiler -> contextPool.ownedContexts(pluginId(compiler), CompilerContext.class))
                        .<CompilerContext<?>>map(context -> context)
                        .collect(Collectors.toUnmodifiableList());
                connections = report.describe();
            }
            CPU cpu = getCPU().orElse(null);
            Memory memory = getMemory().orElse(null);
            String cpuTitle = getPluginDescriptor(cpu).map(PluginDescriptor::title).orElse("CPU");
            CPUContext cpuContext = null;
            if (cpu != null) {
                long cpuId = pluginId(cpu);
                cpuContext = contextPool.findOwned(cpuId, CPUContext.class).orElseThrow(() ->
                        new ContextNotFoundException("Configured CPU " + cpuTitle + " has no CPUContext"));
                try {
                    // Follow the CPU's configured memory connection, including any intervening bus.
                    inspectionMemory = contextPool.get(cpuId, MemoryContext.class);
                } catch (ContextNotFoundException ignored) {
                    // A virtual computer can still expose its configured memory without a CPU memory connection.
                }
            }
            if (inspectionMemory == null && memory != null) {
                inspectionMemory = contextPool.findOwned(pluginId(memory), MemoryContext.class).orElse(null);
            }
            controller = new EmulationController(cpu, cpuContext, memory, getDevices(), getCompiler().orElse(null));
            if (cpu != null) {
                debugger = new DebuggerSession(cpu, cpuTitle, cpuContext, inspectionMemory,
                        computerConfig.getConfig(), annotations);
                controller.attachDebugger(debugger);
            }
            execution = controller;
            LOGGER.info("{} plugin connections{}  {}", computerConfig.getName(), System.lineSeparator(), connections);
        } catch (PluginInitializationException | RuntimeException | Error failure) {
            if (controller != null && controller != execution) closeAfterFailure(controller, failure);
            closeAfterFailure(this, failure);
            throw failure;
        }
    }

    /** Runs a compiler operation independently of the CPU and keeps the compiler alive until completion. */
    public synchronized CompletableFuture<Optional<PublishedProgram>> compileAsync(
            Path source, Optional<Path> output, CompilerListener listener) {
        if (destroyed) return CompletableFuture.failedFuture(new IllegalStateException("Virtual computer is closing"));
        CompletableFuture<Optional<PublishedProgram>> result = compilationFinished.thenApplyAsync(
                ignored -> compile(source, output, listener));
        compilationFinished = result.handle((outcome, failure) -> null);
        return result.copy();
    }

    private Optional<PublishedProgram> compile(Path source, Optional<Path> output, CompilerListener listener) {
        Map<CompilerContext<?>, CompiledProgram<?>> previousPrograms = new IdentityHashMap<>();
        compilerContexts.forEach(context -> context.getCompiledProgram()
                .ifPresent(program -> previousPrograms.put(context, program)));
        Compiler compiler = getCompiler().orElseThrow();
        compiler.addCompilerListener(listener);
        try {
            compiler.compile(source, output);
        } finally {
            compiler.removeCompilerListener(listener);
        }

        List<ProgramLoadTarget<?>> targets = new ArrayList<>();
        Memory memory = getMemory().orElse(null);
        CompiledProgram<?> firstProgram = null;
        for (CompilerContext<?> context : compilerContexts) {
            CompiledProgram<?> program = collectProgram(context, previousPrograms.get(context), memory, targets);
            if (firstProgram == null) {
                firstProgram = program;
            }
        }
        if (firstProgram == null && targets.isEmpty()) return Optional.empty();
        return Optional.of(new PublishedProgram(firstProgram, targets));
    }

    private static <C> CompiledProgram<C> collectProgram(CompilerContext<C> context, CompiledProgram<?> previous,
                                                         Memory memory, List<ProgramLoadTarget<?>> targets) {
        CompiledProgram<C> program = context.getCompiledProgram().filter(current -> current != previous).orElse(null);
        context.getCompiledProgramListeners().forEach((listener, name) ->
                targets.add(new ProgramLoadTarget<>(name, program, listener, listener == memory)));
        return program;
    }

    public CompletableFuture<EmulationController.LoadOutcome> loadProgram(PublishedProgram publication, Integer startOverride) {
        return publication.executionTarget
                .map(target -> loadProgram(target, startOverride))
                .orElseGet(() -> CompletableFuture.failedFuture(
                        new IllegalStateException("Memory does not support this compiled program")));
    }

    public CompletableFuture<EmulationController.LoadOutcome> loadProgram(ProgramLoadTarget<?> target, Integer startOverride) {
        if (!target.enabled) {
            return CompletableFuture.failedFuture(new IllegalStateException("Load target is unavailable"));
        }
        if (!target.loadsMemory) {
            return CompletableFuture.runAsync(target::load).thenApply(ignored -> EmulationController.LoadOutcome.LOADED);
        }
        CompiledProgram<?> program = target.program;
        return getExecution().orElseThrow().loadProgram(program, target::load, startOverride)
                .thenApply(outcome -> {
                    if (applicationApi != null) applicationApi.setProgramLocation(program.getEntryPoint().orElse(0));
                    return outcome;
                });
    }

    public static final class PublishedProgram {
        private final CompiledProgram<?> program;
        private final List<ProgramLoadTarget<?>> targets;
        private final Optional<ProgramLoadTarget<?>> executionTarget;

        public PublishedProgram(CompiledProgram<?> program, List<ProgramLoadTarget<?>> targets) {
            this.targets = List.copyOf(targets);
            this.executionTarget = this.targets.stream().filter(target -> target.enabled && target.loadsMemory).findFirst();
            this.program = executionTarget.<CompiledProgram<?>>map(target -> target.program).orElse(program);
        }

        public Optional<CompiledProgram<?>> getProgram() {
            return Optional.ofNullable(program);
        }

        public boolean isLoadable() {
            return executionTarget.isPresent();
        }

        public List<ProgramLoadTarget<?>> getTargets() {
            return targets;
        }
    }

    private String pluginName(long pluginId) {
        PluginMeta plugin = pluginsById.get(pluginId);
        return plugin == null ? Long.toString(pluginId) : plugin.pluginConfig.getPluginName() + " #" + pluginId;
    }

    public Optional<DebuggerSession> getDebugger() { return Optional.ofNullable(debugger); }

    public Optional<MemoryContext<?>> getInspectionMemory() {
        return Optional.ofNullable(inspectionMemory);
    }

    private long pluginId(Plugin plugin) {
        return pluginsById.entrySet().stream()
                .filter(entry -> entry.getValue().pluginInstance == plugin)
                .mapToLong(Map.Entry::getKey)
                .findFirst().orElseThrow();
    }

    public Optional<EmulationController> getExecution() {
        return Optional.ofNullable(execution);
    }

    public MachineControl getMachineControl() {
        EmulationController controller = execution;
        return destroyed || controller == null ? MachineControl.UNAVAILABLE : controller;
    }

    public MemoryAnnotations getAnnotations() {
        return annotations;
    }

    public void reset() {
        getExecution().orElseThrow(() -> new IllegalStateException("Initialize machine before reset")).reset().join();
    }

    @Override
    public boolean isConnected(long pluginA, long pluginB) {
        PluginMeta from = pluginsById.get(pluginA);
        PluginMeta to = pluginsById.get(pluginB);
        if (from == null || to == null) return false;
        String fst = from.pluginConfig.getPluginId();
        String snd = to.pluginConfig.getPluginId();

        return computerConfig.getConnections().stream()
                .anyMatch(connection -> connection.allowsOrdinaryLookup(fst, snd));
    }

    @Override
    public List<Port> findConnectedPorts(long requester, String localPort) {
        PluginMeta consumer = pluginsById.get(requester);
        if (consumer == null) {
            return List.of();
        }
        String configId = consumer.pluginConfig.getPluginId();
        return computerConfig.getConnections().stream()
                .flatMap(connection -> connection.connectedPort(configId, localPort).stream())
                .flatMap(endpoint -> pluginsById.entrySet().stream()
                        .filter(entry -> entry.getValue().pluginConfig.getPluginId().equals(endpoint.pluginId))
                        .map(entry -> new Port(entry.getKey(), endpoint.portId)))
                .collect(Collectors.toList());
    }

    public Optional<Compiler> getCompiler() {
        return pluginsOfType(PLUGIN_TYPE.COMPILER).stream().map(Compiler.class::cast).findFirst();
    }

    public Optional<CPU> getCPU() {
        return pluginsOfType(PLUGIN_TYPE.CPU).stream().map(CPU.class::cast).findFirst();
    }

    public Optional<Memory> getMemory() {
        return pluginsOfType(PLUGIN_TYPE.MEMORY).stream().map(Memory.class::cast).findFirst();
    }

    public List<Device> getDevices() {
        return pluginsOfType(PLUGIN_TYPE.DEVICE).stream().map(Device.class::cast).collect(Collectors.toList());
    }

    private List<Plugin> pluginsOfType(PLUGIN_TYPE type) {
        return pluginsByType.getOrDefault(type, List.of());
    }

    @Override
    public void close() {
        closeAndReportFailures().forEach(failure -> LOGGER.error("Could not close virtual computer", failure));
    }

    public void validateOverrides() {
        for (PluginMeta plugin : pluginsById.values()) {
            if (plugin.pluginSettings instanceof PluginSettingsImpl) {
                ((PluginSettingsImpl) plugin.pluginSettings).validateOverrides();
            }
        }
    }

    /** Closes the virtual computer and returns any failures encountered while releasing its resources. */
    public List<Throwable> closeAndReportFailures() {
        CompletableFuture<Void> finished;
        synchronized (this) {
            if (destroyed) return List.of();
            destroyed = true;
            finished = compilationFinished;
        }
        finished.join();
        if (execution != null) execution.close();
        List<Throwable> failures = new ArrayList<>();
        if (debugger != null) closeResource(failures, debugger::close);
        List<Plugin> devices = new ArrayList<>(pluginsOfType(PLUGIN_TYPE.DEVICE));
        Collections.reverse(devices);
        devices.forEach(device -> closeResource(failures, device::destroy));
        getCPU().ifPresent(cpu -> closeResource(failures, cpu::destroy));
        getMemory().ifPresent(memory -> closeResource(failures, memory::destroy));
        getCompiler().ifPresent(compiler -> closeResource(failures, compiler::destroy));
        if (pluginClassLoader != null) closeResource(failures, pluginClassLoader);
        closeResource(failures, computerConfig::close);
        return failures;
    }

    private static void closeResource(List<Throwable> failures, AutoCloseable resource) {
        try {
            resource.close();
        } catch (Throwable failure) {
            failures.add(failure);
        }
    }

    private static void closeAfterFailure(AutoCloseable resource, Throwable failure) {
        try {
            resource.close();
        } catch (Throwable closeError) {
            if (closeError != failure) failure.addSuppressed(closeError);
        }
    }

    private static void destroyPlugins(Collection<PluginMeta> plugins) {
        List<PluginMeta> reversed = new ArrayList<>(plugins);
        Collections.reverse(reversed);
        reversed.forEach(meta -> safeDestroy(meta.pluginInstance));
    }

    private static void safeDestroy(Plugin plugin) {
        try {
            plugin.destroy();
        } catch (Throwable e) {
            LOGGER.error("Plugin {} failed to destroy", plugin, e);
        }
    }
    static class PluginMeta {
        final PluginSettings pluginSettings;
        final Plugin pluginInstance;
        final PluginConfig pluginConfig;
        final PluginDescriptor descriptor;

        public PluginMeta(PluginSettings pluginSettings, Plugin pluginInstance, PluginConfig pluginConfig) {
            this(pluginSettings, pluginInstance, pluginConfig, null);
        }

        private PluginMeta(PluginSettings pluginSettings, Plugin pluginInstance, PluginConfig pluginConfig,
                           PluginDescriptor descriptor) {
            this.pluginSettings = Objects.requireNonNull(pluginSettings);
            this.pluginInstance = Objects.requireNonNull(pluginInstance);
            this.pluginConfig = Objects.requireNonNull(pluginConfig);
            this.descriptor = descriptor;
        }
    }
}
