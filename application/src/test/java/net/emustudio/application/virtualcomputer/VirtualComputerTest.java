/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.application.virtualcomputer.PluginLoader.LoadedPlugin;
import net.emustudio.application.virtualcomputer.VirtualComputer.PluginMeta;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import org.junit.Test;

import javax.swing.JFrame;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.Assert.*;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class VirtualComputerTest {
    private final List<String> events = new ArrayList<>();
    private final ComputerConfig computerConfig = mock(ComputerConfig.class);
    private final AutoCloseable pluginClassLoader = () -> events.add("close loader");

    @Test
    public void typeGettersFindConfiguredPluginsOrNothing() {
        Compiler compiler = mock(Compiler.class);
        CPU cpu = mock(CPU.class);
        Memory memory = mock(Memory.class);
        Device terminal = mock(Device.class);
        Device tape = mock(Device.class);
        Map<Long, PluginMeta> plugins = plugins(compiler, cpu, memory, terminal, tape);

        VirtualComputer computer = new VirtualComputer(computerConfig, plugins);
        VirtualComputer empty = new VirtualComputer(computerConfig, Map.of());

        assertSame(compiler, computer.getCompiler().orElseThrow());
        assertSame(cpu, computer.getCPU().orElseThrow());
        assertSame(memory, computer.getMemory().orElseThrow());
        assertEquals(List.of(terminal, tape), computer.getDevices());
        assertTrue(empty.getCompiler().isEmpty());
        assertTrue(empty.getCPU().isEmpty());
        assertTrue(empty.getMemory().isEmpty());
        assertTrue(empty.getDevices().isEmpty());
    }

    @Test
    public void initializeRunsCompilerMemoryCpuThenDevicesInConfigurationOrder() throws Exception {
        VirtualComputer computer = new VirtualComputer(computerConfig, plugins(
                recording(Device.class, "terminal"),
                recording(CPU.class, "cpu"),
                recording(Compiler.class, "compiler"),
                recording(Memory.class, "memory"),
                recording(Device.class, "tape")));

        computer.initialize(new ContextPoolImpl(0));

        assertEquals(List.of("initialize compiler", "initialize memory", "initialize cpu",
                "initialize terminal", "initialize tape"), events);
    }

    @Test
    public void connectionsAllowLookupOnlyInTheirDirection() {
        long compiler = 1;
        long cpu = 2;
        long device = 3;
        when(computerConfig.getConnections()).thenReturn(List.of(
                PluginConnection.create("plugin-1", "plugin-2", false, List.of()),
                PluginConnection.create("plugin-2", "plugin-3", true, List.of())));
        VirtualComputer computer = new VirtualComputer(computerConfig, plugins(
                mock(Compiler.class), mock(CPU.class), mock(Device.class)));

        assertTrue(computer.isConnected(compiler, cpu));
        assertFalse(computer.isConnected(cpu, compiler));
        assertTrue(computer.isConnected(cpu, device));
        assertTrue(computer.isConnected(device, cpu));
        assertFalse(computer.isConnected(compiler, device));
    }

    @Test
    public void constructPluginsCreatesOneInstancePerConfigurationPairedByPluginPath() throws Exception {
        PluginConfig compilerConfig = pluginConfig("compiler", PLUGIN_TYPE.COMPILER, "/tmp/compiler.jar");
        PluginConfig firstMemoryConfig = pluginConfig("memory-1", PLUGIN_TYPE.MEMORY, "/tmp/memory.jar");
        PluginConfig secondMemoryConfig = pluginConfig("memory-2", PLUGIN_TYPE.MEMORY, "/tmp/memory.jar");
        Map<File, LoadedPlugin> loadedPlugins = new LinkedHashMap<>();
        loadedPlugins.put(new File("/tmp/memory.jar"), new LoadedPlugin(TestMemoryPlugin.class, null));
        loadedPlugins.put(new File("/tmp/compiler.jar"), new LoadedPlugin(TestCompilerPlugin.class, null));
        ApplicationApi api = mock(ApplicationApi.class);

        Map<Long, PluginMeta> plugins = construct(loadedPlugins,
                List.of(compilerConfig, firstMemoryConfig, secondMemoryConfig), api);

        TestCompilerPlugin compiler = (TestCompilerPlugin) plugins.get(1L).pluginInstance;
        assertEquals(1L, compiler.pluginId);
        assertSame(api, compiler.api);
        assertNotNull(compiler.settings);
        assertTrue(plugins.get(2L).pluginInstance instanceof TestMemoryPlugin);
        assertTrue(plugins.get(3L).pluginInstance instanceof TestMemoryPlugin);
        assertNotSame(plugins.get(2L).pluginInstance, plugins.get(3L).pluginInstance);
    }

    @Test
    public void constructPluginsRejectsPluginThatDoesNotImplementTheConfiguredType() {
        PluginConfig config = pluginConfig("compiler", PLUGIN_TYPE.COMPILER, "/tmp/compiler.jar");
        Map<File, LoadedPlugin> loadedPlugins = Map.of(
                new File("/tmp/compiler.jar"), new LoadedPlugin(NotACompilerPlugin.class, null));

        assertThrows(InvalidPluginException.class,
                () -> construct(loadedPlugins, List.of(config), mock(ApplicationApi.class)));
    }

    @Test
    public void constructionFailureDestroysAlreadyConstructedPluginsInReverseOrder() {
        TestCompilerPlugin.destroyedIds.clear();
        Map<File, LoadedPlugin> loadedPlugins = Map.of(
                new File("/tmp/compiler.jar"), new LoadedPlugin(TestCompilerPlugin.class, null),
                new File("/tmp/broken.jar"), new LoadedPlugin(BrokenCompilerPlugin.class, null));
        List<PluginConfig> configs = List.of(
                pluginConfig("first", PLUGIN_TYPE.COMPILER, "/tmp/compiler.jar"),
                pluginConfig("second", PLUGIN_TYPE.COMPILER, "/tmp/compiler.jar"),
                pluginConfig("broken", PLUGIN_TYPE.COMPILER, "/tmp/broken.jar"));

        InvalidPluginException failure = assertThrows(InvalidPluginException.class,
                () -> construct(loadedPlugins, configs, mock(ApplicationApi.class)));

        assertEquals("Plug-in main class does not have proper constructor", failure.getMessage());
        assertEquals(List.of(2L, 1L), TestCompilerPlugin.destroyedIds);
    }

    @Test
    public void constructorFailureIsReportedWithThePluginClassAndCause() {
        InvalidPluginException failure = assertThrows(InvalidPluginException.class,
                () -> VirtualComputer.createPluginInstance(1L, ThrowingCompilerPlugin.class,
                        mock(ApplicationApi.class), PluginSettings.UNAVAILABLE));

        assertEquals("Failed to construct plug-in " + ThrowingCompilerPlugin.class.getName()
                + ": Invalid compiler setting", failure.getMessage());
        assertEquals(IllegalArgumentException.class, failure.getCause().getClass());
    }

    @Test
    public void createPluginInstanceRequiresTheStandardConstructorAndAnApplicationApi() {
        assertThrows(InvalidPluginException.class, () -> VirtualComputer.createPluginInstance(
                1L, BrokenCompilerPlugin.class, mock(ApplicationApi.class), PluginSettings.UNAVAILABLE));
        assertThrows(NullPointerException.class, () -> VirtualComputer.createPluginInstance(
                1L, TestCompilerPlugin.class, null, PluginSettings.UNAVAILABLE));
    }

    @Test
    public void initializationFailureSurvivesCleanupFailureAndCloseStillReleasesEverything() throws Exception {
        Memory memory = recording(Memory.class, "memory");
        Device device = recording(Device.class, "device");
        PluginInitializationException failure = new PluginInitializationException("bad memory");
        doThrow(failure).when(memory).initialize();
        failDestroy(device, "device", new AssertionError("destroy failed"));
        recordClose(computerConfig);
        VirtualComputer computer = new VirtualComputer(computerConfig, plugins(
                recording(Compiler.class, "compiler"), memory, device), pluginClassLoader);

        PluginInitializationException thrown = assertThrows(PluginInitializationException.class,
                () -> computer.initialize(new ContextPoolImpl(0)));
        events.clear();
        computer.close();

        assertSame(failure, thrown);
        assertEquals(List.of("destroy device", "destroy memory", "destroy compiler", "close loader", "close config"),
                events);
    }

    @Test
    public void closeAttemptsEveryStepInReverseInitializationOrderOnlyOnce() throws Exception {
        Device badDevice = recording(Device.class, "bad device");
        RuntimeException destroyFailure = new RuntimeException("boom");
        failDestroy(badDevice, "bad device", destroyFailure);
        recordClose(computerConfig);
        VirtualComputer computer = new VirtualComputer(computerConfig, plugins(
                recording(Compiler.class, "compiler"),
                recording(Memory.class, "memory"),
                recording(CPU.class, "cpu"),
                badDevice,
                recording(Device.class, "good device")), pluginClassLoader);

        List<Throwable> firstClose = computer.closeAndReportFailures();
        List<Throwable> secondClose = computer.closeAndReportFailures();

        assertEquals(List.of(destroyFailure), firstClose);
        assertTrue(secondClose.isEmpty());
        assertEquals(List.of("destroy good device", "destroy bad device", "destroy cpu", "destroy memory",
                "destroy compiler", "close loader", "close config"), events);
    }

    private <T extends Plugin> T recording(Class<T> type, String name) throws Exception {
        T plugin = mock(type);
        doAnswer(call -> events.add("initialize " + name)).when(plugin).initialize();
        doAnswer(call -> events.add("destroy " + name)).when(plugin).destroy();
        return plugin;
    }

    private void failDestroy(Plugin plugin, String name, Throwable failure) {
        doAnswer(call -> {
            events.add("destroy " + name);
            throw failure;
        }).when(plugin).destroy();
    }

    private void recordClose(ComputerConfig config) {
        doAnswer(call -> events.add("close config")).when(config).close();
    }

    /** Assigns plugin IDs 1, 2, ... with configuration IDs plugin-1, plugin-2, ... in argument order. */
    private static Map<Long, PluginMeta> plugins(Plugin... instances) {
        Map<Long, PluginMeta> plugins = new LinkedHashMap<>();
        for (Plugin instance : instances) {
            long pluginId = plugins.size() + 1L;
            String configId = "plugin-" + pluginId;
            PluginConfig config = pluginConfig(configId, typeOf(instance), "/tmp/" + configId + ".jar");
            plugins.put(pluginId, new PluginMeta(PluginSettings.UNAVAILABLE, instance, config, null));
        }
        return plugins;
    }

    private static PLUGIN_TYPE typeOf(Plugin instance) {
        if (instance instanceof Compiler) {
            return PLUGIN_TYPE.COMPILER;
        }
        if (instance instanceof CPU) {
            return PLUGIN_TYPE.CPU;
        }
        if (instance instanceof Memory) {
            return PLUGIN_TYPE.MEMORY;
        }
        return PLUGIN_TYPE.DEVICE;
    }

    private static PluginConfig pluginConfig(String id, PLUGIN_TYPE type, String pluginFile) {
        return PluginConfig.create(id, type, id, pluginFile, SchemaPoint.of(0, 0), Config.inMemory());
    }

    private static Map<Long, PluginMeta> construct(Map<File, LoadedPlugin> loadedPlugins, List<PluginConfig> configs,
                                                   ApplicationApi api) throws InvalidPluginException {
        return VirtualComputer.constructPlugins(loadedPlugins, configs, api,
                new AppSettings(Config.inMemory(), true), () -> { }, config -> Set.of());
    }

    public static class TestCompilerPlugin implements Compiler {
        static final List<Long> destroyedIds = new ArrayList<>();
        final long pluginId;
        final ApplicationApi api;
        final PluginSettings settings;

        public TestCompilerPlugin(long pluginId, ApplicationApi api, PluginSettings settings) {
            this.pluginId = pluginId;
            this.api = api;
            this.settings = settings;
        }

        @Override public void addCompilerListener(CompilerListener listener) {}
        @Override public void removeCompilerListener(CompilerListener listener) {}
        @Override public void compile(Path inputPath, Optional<Path> outputPath) {}
        @Override public LexicalAnalyzer createLexer() { return null; }
        @Override public List<FileType> getSourceFileTypes() { return List.of(); }
        @Override public List<FileType> getOutputFileTypes() { return List.of(); }
        @Override public void reset() {}
        @Override public void initialize() {}
        @Override public void destroy() { destroyedIds.add(pluginId); }
        @Override public void showSettings(JFrame parent) {}
        @Override public boolean isShowSettingsSupported() { return false; }
        @Override public boolean isAutomationSupported() { return false; }
    }

    public static final class ThrowingCompilerPlugin extends TestCompilerPlugin {
        public ThrowingCompilerPlugin(long pluginId, ApplicationApi api, PluginSettings settings) {
            super(pluginId, api, settings);
            throw new IllegalArgumentException("Invalid compiler setting");
        }
    }

    public static final class BrokenCompilerPlugin extends TestCompilerPlugin {
        public BrokenCompilerPlugin() {
            super(0, null, null);
        }
    }

    public static final class NotACompilerPlugin implements Plugin {
        public NotACompilerPlugin(long pluginId, ApplicationApi api, PluginSettings settings) {}

        @Override public void reset() {}
        @Override public void initialize() {}
        @Override public void destroy() {}
        @Override public void showSettings(JFrame parent) {}
        @Override public boolean isShowSettingsSupported() { return false; }
        @Override public boolean isAutomationSupported() { return false; }
    }

    public static final class TestMemoryPlugin implements Memory {
        public TestMemoryPlugin(long pluginId, ApplicationApi api, PluginSettings settings) {}

        @Override public void reset() {}
        @Override public void initialize() {}
        @Override public void destroy() {}
        @Override public void showSettings(JFrame parent) {}
        @Override public boolean isShowSettingsSupported() { return false; }
    }
}
