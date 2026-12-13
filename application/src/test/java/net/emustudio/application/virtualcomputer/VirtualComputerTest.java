/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import static net.emustudio.application.TestCpu.context;
import static net.emustudio.application.TestCpu.mockCpu;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.DebuggerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.emulation.debugger.UserAnnotations;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.virtualcomputer.PluginLoader.LoadedPlugin;
import net.emustudio.application.virtualcomputer.VirtualComputer.PluginMeta;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.AbstractCompilerContext;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.InOrder;

import javax.swing.*;
import java.io.File;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class VirtualComputerTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    @SuppressWarnings("unchecked")
    public void savedAnnotationsLoadWithoutMemoryReadsAndStaySharedWithPlugins() throws Exception {
        Path computerPath = temporary.getRoot().toPath().resolve("computer.toml");
        int labelAddress = 3;
        String label = "saved label";
        CPU cpu = mockCpu();
        MemoryContext<Byte> memoryContext = mock(MemoryContext.class);
        when(cpu.getAddressSpaceSize()).thenReturn(16);
        try (ComputerConfig config = ComputerConfig.create("Test computer", computerPath)) {
            new DebuggerConfig(config.getConfig())
                    .setAnnotations(List.of(new UserAnnotations.Entry(labelAddress, label, "CODE")));
        }

        ContextPoolImpl contextPool = new ContextPoolImpl(0);
        contextPool.register(1, context(cpu), CPUContext.class);
        contextPool.register(2, memoryContext, MemoryContext.class);
        try (VirtualComputer computer = new VirtualComputer(ComputerConfig.load(computerPath), plugins(
                plugin(1, pluginConfig("cpu", PLUGIN_TYPE.CPU), cpu),
                plugin(2, pluginConfig("memory", PLUGIN_TYPE.MEMORY), mock(Memory.class))))) {
            ApplicationApi api = new ApplicationApiImpl(contextPool, mock(Dialogs.class), null, computer);

            computer.initialize(contextPool);

            DebuggerSession debugger = computer.getDebugger().orElseThrow();
            assertEquals(label, debugger.annotations().get(labelAddress).label);
            assertTrue(api.getAnnotations().at(labelAddress).stream().anyMatch(entry -> label.equals(entry.text)));
            verify(memoryContext, never()).read(anyInt());
            verify(memoryContext, never()).read(anyInt(), anyInt());
            verify(memoryContext, never()).peek(anyInt());

            debugger.editAnnotations(annotations -> annotations.remove(annotations.get(labelAddress)));

            assertTrue("Debugger edits should reach the plugin annotation API", api.getAnnotations().at(labelAddress).isEmpty());
        }
    }

    @Test
    public void earlierBusContextCannotOverrideConfiguredCpuProgramCounter() throws Exception {
        int cpuAddress = 6;
        int busAddress = 2;
        CPU cpu = mockCpu();
        when(cpu.getAddressSpaceSize()).thenReturn(16);
        when(context(cpu).getInstructionLocation()).thenReturn(cpuAddress);
        CPUContext busContext = mock(CPUContext.class);
        when(busContext.getInstructionLocation()).thenReturn(busAddress);

        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(2, busContext, CPUContext.class);
        contexts.register(1, context(cpu), CPUContext.class);
        try (VirtualComputer computer = new VirtualComputer(
                ComputerConfig.create("Test computer", temporary.getRoot().toPath().resolve("machine.toml")), plugins(
                plugin(1, pluginConfig("cpu", PLUGIN_TYPE.CPU), cpu),
                plugin(2, pluginConfig("bus", PLUGIN_TYPE.DEVICE), mock(Device.class))))) {
            ComputerConfig config = computer.getComputerConfig();
            config.setConnections(List.of(PluginConnection.create("cpu", "bus", true, List.of())));
            new DebuggerConfig(config.getConfig()).setBreakpoints(List.of(cpuAddress));

            computer.initialize(contexts);
            DebuggerSession debugger = computer.getDebugger().orElseThrow();
            boolean stopsBeforeInstruction = debugger.beforeStep();

            assertEquals("Execution should report the configured CPU's program counter",
                    cpuAddress, computer.getExecution().orElseThrow().getInstructionLocation());
            assertTrue("Debugger should stop at the configured CPU's program counter", stopsBeforeInstruction);
            assertEquals(OptionalInt.of(cpuAddress), debugger.takeBreakpointHit());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void inspectionFollowsCpuAddressMappingAndInvalidatesAfterAnEdit() throws Exception {
        int cpuAddress = 0;
        int backingAddress = 5;
        byte mappedValue = 42;
        CPU cpu = mockCpu();
        when(cpu.getAddressSpaceSize()).thenReturn(16);
        MemoryContext<Byte> backingMemory = mock(MemoryContext.class);
        AbstractMemoryContext<Byte> mappedMemory = mock(AbstractMemoryContext.class,
                withSettings().useConstructor().defaultAnswer(CALLS_REAL_METHODS));
        // The bus maps CPU address 0 to a different cell in backing memory.
        when(backingMemory.peek(cpuAddress)).thenReturn((byte) 0);
        when(backingMemory.peek(backingAddress)).thenReturn(mappedValue);
        doAnswer(call -> backingMemory.peek(backingAddress)).when(mappedMemory).peek(cpuAddress);
        ComputerConfig config = mock(ComputerConfig.class);
        when(config.getConnections()).thenReturn(List.of(
                PluginConnection.create("cpu", "bus", true, List.of()),
                PluginConnection.create("bus", "memory", true, List.of())));
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(1, context(cpu), CPUContext.class);
        contexts.register(2, backingMemory, MemoryContext.class);
        contexts.register(3, mappedMemory, MemoryContext.class);

        try (VirtualComputer computer = new VirtualComputer(config, plugins(
                plugin(1, pluginConfig("cpu", PLUGIN_TYPE.CPU), cpu),
                plugin(2, pluginConfig("memory", PLUGIN_TYPE.MEMORY), mock(Memory.class)),
                plugin(3, pluginConfig("bus", PLUGIN_TYPE.DEVICE), mock(Device.class))))) {
            computer.initialize(contexts);
            DebuggerSession debugger = computer.getDebugger().orElseThrow();
            MemoryContext<?> inspectionMemory = computer.getInspectionMemory().orElseThrow();

            Object inspectedByte = inspectionMemory.peek(cpuAddress);

            assertSame("The debugger and window share the CPU-visible memory", debugger.memory, inspectionMemory);
            assertEquals("Inspection should read the mapped backing cell", Byte.valueOf(mappedValue), inspectedByte);
            verify(mappedMemory, never()).read(anyInt());

            // Simulate the event a mapped provider publishes after a write.
            long revision = debugger.memoryRevision();

            mappedMemory.notifyMemoryContentChanged(cpuAddress);

            assertTrue(debugger.memoryRevision() > revision);

            computer.close();
            long closedRevision = debugger.memoryRevision();

            mappedMemory.notifyMemoryContentChanged(cpuAddress);

            assertEquals("Closing the machine detaches its debugger from memory", closedRevision, debugger.memoryRevision());
        }
    }

    @Test
    public void getCPUWorks() {
        CPU instance = mockCpu();
        VirtualComputer vc = new VirtualComputer(mock(ComputerConfig.class), plugins(plugin(0L, pluginConfig("cpu", PLUGIN_TYPE.CPU), instance)));
        assertSame(instance, vc.getCPU().orElseThrow());
    }

    @Test
    public void getMemoryWorks() {
        Memory instance = mock(Memory.class);
        VirtualComputer vc = new VirtualComputer(mock(ComputerConfig.class), plugins(plugin(0L, pluginConfig("memory", PLUGIN_TYPE.MEMORY), instance)));
        assertSame(instance, vc.getMemory().orElseThrow());
    }

    @Test
    public void getCompilerWorks() {
        Compiler instance = mock(Compiler.class);
        VirtualComputer vc = new VirtualComputer(mock(ComputerConfig.class), plugins(plugin(0L, pluginConfig("compiler", PLUGIN_TYPE.COMPILER), instance)));
        assertSame(instance, vc.getCompiler().orElseThrow());
    }

    @Test
    public void getDevicesWorks() {
        Device d1 = mock(Device.class), d2 = mock(Device.class);
        VirtualComputer vc = new VirtualComputer(mock(ComputerConfig.class), plugins(
                plugin(0L, pluginConfig("device-1", PLUGIN_TYPE.DEVICE), d1),
                plugin(1L, pluginConfig("device-2", PLUGIN_TYPE.DEVICE), d2)
        ));
        assertEquals(List.of(d1, d2), vc.getDevices());
    }

    @Test
    public void gettersReturnEmptyWhenPluginTypeIsMissing() {
        VirtualComputer vc = new VirtualComputer(mock(ComputerConfig.class), new LinkedHashMap<>());
        assertTrue(vc.getCompiler().isEmpty());
        assertTrue(vc.getCPU().isEmpty());
        assertTrue(vc.getMemory().isEmpty());
        assertTrue(vc.getDevices().isEmpty());
    }

    @Test
    public void initializeSetsComputerAndInitializesPluginsInTypeOrder() throws Exception {
        Compiler compiler = mock(Compiler.class);
        Memory memory = mock(Memory.class);
        CPU cpu = mockCpu();
        Device d1 = mock(Device.class), d2 = mock(Device.class);
        ContextPoolImpl contextPool = new ContextPoolImpl(0);
        contextPool.register(20L, net.emustudio.application.TestCpu.context(cpu), net.emustudio.emulib.plugin.cpu.CPUContext.class);

        Map<Long, PluginMeta> pluginMetas = new LinkedHashMap<>();
        pluginMetas.put(10L, pluginMeta(pluginConfig("device-1", PLUGIN_TYPE.DEVICE), d1));
        pluginMetas.put(20L, pluginMeta(pluginConfig("cpu", PLUGIN_TYPE.CPU), cpu));
        pluginMetas.put(30L, pluginMeta(pluginConfig("compiler", PLUGIN_TYPE.COMPILER), compiler));
        pluginMetas.put(40L, pluginMeta(pluginConfig("memory", PLUGIN_TYPE.MEMORY), memory));
        pluginMetas.put(50L, pluginMeta(pluginConfig("device-2", PLUGIN_TYPE.DEVICE), d2));

        VirtualComputer vc = new VirtualComputer(mock(ComputerConfig.class), pluginMetas);
        vc.initialize(contextPool);
        assertSame(net.emustudio.application.TestCpu.context(cpu), vc.getExecution().orElseThrow().cpuContext());

        InOrder inOrder = inOrder(compiler, memory, cpu, d1, d2);
        inOrder.verify(compiler).initialize();
        inOrder.verify(memory).initialize();
        inOrder.verify(cpu).initialize();
        inOrder.verify(d1).initialize();
        inOrder.verify(d2).initialize();
    }

    @Test
    public void resetResetsAllPresentPlugins() throws Exception {
        Compiler compiler = mock(Compiler.class);
        Memory memory = mock(Memory.class);
        CPU cpu = mockCpu();
        Device device = mock(Device.class);

        VirtualComputer vc = new VirtualComputer(mock(ComputerConfig.class), plugins(
                plugin(0L, pluginConfig("compiler", PLUGIN_TYPE.COMPILER), compiler),
                plugin(1L, pluginConfig("memory", PLUGIN_TYPE.MEMORY), memory),
                plugin(2L, pluginConfig("cpu", PLUGIN_TYPE.CPU), cpu),
                plugin(3L, pluginConfig("device", PLUGIN_TYPE.DEVICE), device)
        ));
        ContextPoolImpl contextPool = new ContextPoolImpl(0);
        contextPool.register(2L, net.emustudio.application.TestCpu.context(cpu), net.emustudio.emulib.plugin.cpu.CPUContext.class);
        try {
            vc.initialize(contextPool);
            vc.reset();

            verify(compiler).reset();
            verify(memory).reset();
            verify(cpu).reset();
            verify(device).reset();
        } finally {
            vc.close();
        }
    }

    @Test
    public void memoryOnlyMachineInspectsConfiguredMemoryAndResetsWithoutADebugger() throws Exception {
        Memory memory = mock(Memory.class);
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        MemoryContext<?> memoryContext = mock(MemoryContext.class);
        contexts.register(2L, mock(MemoryContext.class), MemoryContext.class);
        contexts.register(1L, memoryContext, MemoryContext.class);
        VirtualComputer computer = new VirtualComputer(mock(ComputerConfig.class), plugins(
                plugin(1L, pluginConfig("memory", PLUGIN_TYPE.MEMORY), memory)));
        try (computer) {
            computer.initialize(contexts);

            assertTrue(computer.getDebugger().isEmpty());
            assertSame(memoryContext, computer.getInspectionMemory().orElseThrow());
            assertEquals(-1, computer.getExecution().orElseThrow().getInstructionLocation());

            computer.reset();

            verify(memory).reset();
        }
        assertTrue(computer.getExecution().orElseThrow().isBusy());
    }

    @Test
    public void isConnectedHonorsDirectionality() {
        ComputerConfig computerConfig = mock(ComputerConfig.class);
        when(computerConfig.getConnections()).thenReturn(List.of(
                PluginConnection.create("compiler", "cpu", false, List.of()),
                PluginConnection.create("cpu", "device", true, List.of())
        ));

        VirtualComputer vc = new VirtualComputer(computerConfig, plugins(
                plugin(1L, pluginConfig("compiler", PLUGIN_TYPE.COMPILER), mock(Compiler.class)),
                plugin(2L, pluginConfig("cpu", PLUGIN_TYPE.CPU), mockCpu()),
                plugin(3L, pluginConfig("device", PLUGIN_TYPE.DEVICE), mock(Device.class))
        ));

        assertTrue(vc.isConnected(1L, 2L));
        assertFalse(vc.isConnected(2L, 1L));
        assertTrue(vc.isConnected(2L, 3L));
        assertTrue(vc.isConnected(3L, 2L));
        assertFalse(vc.isConnected(1L, 3L));
    }

    @Test
    public void getComputerConfigAndCloseDelegateToUnderlyingConfig() {
        ComputerConfig computerConfig = mock(ComputerConfig.class);
        VirtualComputer vc = new VirtualComputer(computerConfig, new LinkedHashMap<>());

        assertSame(computerConfig, vc.getComputerConfig());
        vc.close();
        verify(computerConfig).close();
    }

    @Test
    public void constructPluginsCreatesTypedPluginInstancesWithPluginSettings() throws Exception {
        TestCompilerPlugin.lastPluginId = -1;
        TestCompilerPlugin.lastApplicationApi = null;
        TestCompilerPlugin.lastSettings = null;

        ApplicationApi applicationApi = mock(ApplicationApi.class);

        Map<Long, PluginMeta> result = VirtualComputer.constructPlugins(
                loadedPlugins(List.of(pluginConfig("compiler", PLUGIN_TYPE.COMPILER)),
                        List.of(TestCompilerPlugin.class)),
                List.of(pluginConfig("compiler", PLUGIN_TYPE.COMPILER)),
                applicationApi,
                new AppSettings(Config.inMemory(), true),
                () -> {}
        );

        assertEquals(List.of(1L), new ArrayList<>(result.keySet()));
        assertTrue(result.get(1L).pluginInstance instanceof TestCompilerPlugin);
        assertSame(applicationApi, TestCompilerPlugin.lastApplicationApi);
        assertEquals(1L, TestCompilerPlugin.lastPluginId);
        assertNotNull(TestCompilerPlugin.lastSettings);
    }

    @Test
    public void constructPluginsRejectsPluginThatDoesNotImplementExpectedInterface() {
        assertThrows(InvalidPluginException.class, () -> VirtualComputer.constructPlugins(
                loadedPlugins(List.of(pluginConfig("compiler", PLUGIN_TYPE.COMPILER)),
                        List.of(NotACompilerPlugin.class)),
                List.of(pluginConfig("compiler", PLUGIN_TYPE.COMPILER)),
                mock(ApplicationApi.class),
                new AppSettings(Config.inMemory(), true),
                () -> {}
        ));
    }

    @Test
    public void constructPluginsPairsClassesByConfiguredPluginPath() throws Exception {
        PluginConfig compilerConfig = pluginConfig("compiler", PLUGIN_TYPE.COMPILER);
        PluginConfig memoryConfig = pluginConfig("memory", PLUGIN_TYPE.MEMORY);

        Map<File, LoadedPlugin> loadedPlugins = new LinkedHashMap<>();
        loadedPlugins.put(memoryConfig.getPluginPath().toFile(), new LoadedPlugin(TestMemoryPlugin.class, null));
        loadedPlugins.put(compilerConfig.getPluginPath().toFile(), new LoadedPlugin(TestCompilerPlugin.class, null));

        Map<Long, PluginMeta> result = VirtualComputer.constructPlugins(
                loadedPlugins,
                List.of(compilerConfig, memoryConfig),
                mock(ApplicationApi.class),
                new AppSettings(Config.inMemory(), true),
                () -> {}
        );

        assertTrue(result.get(1L).pluginInstance instanceof TestCompilerPlugin);
        assertTrue(result.get(2L).pluginInstance instanceof TestMemoryPlugin);
    }

    @Test
    public void constructPluginsCreatesInstancePerConfigurationOfSamePluginFile() throws Exception {
        PluginConfig first = pluginConfig("plugin", PLUGIN_TYPE.MEMORY);
        PluginConfig second = pluginConfig("plugin", PLUGIN_TYPE.MEMORY);
        Map<File, LoadedPlugin> loadedPlugins = new LinkedHashMap<>();
        loadedPlugins.put(first.getPluginPath().toFile(), new LoadedPlugin(TestMemoryPlugin.class, null));

        Map<Long, PluginMeta> result = VirtualComputer.constructPlugins(
                loadedPlugins,
                List.of(first, second),
                mock(ApplicationApi.class),
                new AppSettings(Config.inMemory(), true),
                () -> {}
        );

        assertEquals(2, result.size());
        assertNotSame(result.get(1L).pluginInstance, result.get(2L).pluginInstance);
    }

    @Test
    public void constructPluginsRejectsMismatchedPluginCounts() {
        PluginConfig compilerConfig = pluginConfig("compiler", PLUGIN_TYPE.COMPILER);
        Map<File, LoadedPlugin> loadedPlugins = new LinkedHashMap<>();
        loadedPlugins.put(compilerConfig.getPluginPath().toFile(), new LoadedPlugin(TestCompilerPlugin.class, null));
        loadedPlugins.put(new File("/tmp/extra.jar"), new LoadedPlugin(TestCompilerPlugin.class, null));

        assertThrows(InvalidPluginException.class, () -> VirtualComputer.constructPlugins(
                loadedPlugins,
                List.of(compilerConfig),
                mock(ApplicationApi.class),
                new AppSettings(Config.inMemory(), true),
                () -> {}
        ));
    }

    @Test
    public void constructionFailureDestroysAlreadyConstructedPluginsInReverseOrder() {
        TestCompilerPlugin.destroyedIds.clear();
        List<PluginConfig> configs = List.of(pluginConfig("first", PLUGIN_TYPE.COMPILER),
                pluginConfig("second", PLUGIN_TYPE.COMPILER), pluginConfig("broken", PLUGIN_TYPE.COMPILER));
        InvalidPluginException failure = assertThrows(InvalidPluginException.class,
                () -> VirtualComputer.constructPlugins(loadedPlugins(configs, List.of(
                        TestCompilerPlugin.class,
                        TestCompilerPlugin.class,
                        BrokenCompilerPlugin.class)), configs,
                        mock(ApplicationApi.class), new AppSettings(Config.inMemory(), true), () -> {}));
        assertEquals("Plug-in main class does not have proper constructor", failure.getMessage());
        assertEquals(List.of(2L, 1L), TestCompilerPlugin.destroyedIds);
    }

    @Test
    public void initializationFailureClosesAllOwnedPluginsLoaderAndConfig() throws Exception {
        Compiler compiler = mock(Compiler.class);
        Memory memory = mock(Memory.class);
        Device device = mock(Device.class);
        AutoCloseable loader = mock(AutoCloseable.class);
        ComputerConfig config = mock(ComputerConfig.class);
        net.emustudio.emulib.plugin.PluginInitializationException failure =
                new net.emustudio.emulib.plugin.PluginInitializationException("bad memory");
        doThrow(failure).when(memory).initialize();
        // Even a broken cleanup must not hide the original initialization failure.
        doThrow(new AssertionError("destroy failed")).when(device).destroy();
        VirtualComputer computer = new VirtualComputer(config, plugins(
                plugin(1, pluginConfig("compiler", PLUGIN_TYPE.COMPILER), compiler),
                plugin(2, pluginConfig("memory", PLUGIN_TYPE.MEMORY), memory),
                plugin(3, pluginConfig("device", PLUGIN_TYPE.DEVICE), device)), loader);
        assertSame(failure, assertThrows(net.emustudio.emulib.plugin.PluginInitializationException.class,
                () -> computer.initialize(new ContextPoolImpl(0))));
        computer.close();
        verify(device).destroy();
        verify(memory).destroy();
        verify(compiler).destroy();
        verify(loader).close();
        verify(config).close();
    }

    @Test
    public void createPluginInstanceRejectsMissingProperConstructor() {
        assertThrows(InvalidPluginException.class, () ->
                VirtualComputer.createPluginInstance(1L, BrokenCompilerPlugin.class, mock(ApplicationApi.class), PluginSettings.UNAVAILABLE)
        );
    }

    @Test
    public void createPluginInstanceReportsConstructorFailure() {
        InvalidPluginException failure = assertThrows(InvalidPluginException.class, () ->
                VirtualComputer.createPluginInstance(1L, ThrowingCompilerPlugin.class,
                        mock(ApplicationApi.class), PluginSettings.UNAVAILABLE)
        );

        assertTrue(failure.getMessage().contains(ThrowingCompilerPlugin.class.getName()));
        assertTrue(failure.getMessage().contains("Invalid compiler setting"));
        assertEquals(IllegalArgumentException.class, failure.getCause().getClass());
        assertEquals("Invalid compiler setting", failure.getCause().getMessage());
    }

    @Test
    public void createPluginInstanceRejectsNullApplicationApi() {
        assertThrows(NullPointerException.class, () ->
                VirtualComputer.createPluginInstance(1L, TestCompilerPlugin.class, null, PluginSettings.UNAVAILABLE)
        );
    }

    @Test
    public void closingWaitsForCompilationBeforeDestroyingTheCompilerAndItsClassLoader() throws Exception {
        Compiler compiler = mock(Compiler.class);
        AutoCloseable classLoader = mock(AutoCloseable.class);
        CountDownLatch buildStarted = new CountDownLatch(1);
        CountDownLatch finishBuild = new CountDownLatch(1);
        CountDownLatch closeStarted = new CountDownLatch(1);
        VirtualComputer computer = new VirtualComputer(mock(ComputerConfig.class), plugins(
                plugin(1, pluginConfig("compiler", PLUGIN_TYPE.COMPILER), compiler)), classLoader);

        Path source = Path.of("source.asm");
        CompilerListener listener = mock(CompilerListener.class);
        doAnswer(call -> {
            buildStarted.countDown();
            try {
                if (!finishBuild.await(2, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting to finish the build");
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(stopped);
            }
            return null;
        }).when(compiler).compile(source, Optional.empty());
        CompletableFuture<Optional<VirtualComputer.PublishedProgram>> compilation =
                computer.compileAsync(source, Optional.empty(), listener);
        try {
            assertTrue(buildStarted.await(2, TimeUnit.SECONDS));
            CompletableFuture<Void> closed = CompletableFuture.runAsync(() -> {
                closeStarted.countDown();
                computer.close();
            });
            assertTrue(closeStarted.await(2, TimeUnit.SECONDS));

            assertThrows(TimeoutException.class, () -> closed.get(100, TimeUnit.MILLISECONDS));
            verify(compiler, never()).destroy();
            verify(classLoader, never()).close();

            finishBuild.countDown();
            assertTrue(compilation.get(2, TimeUnit.SECONDS).isEmpty());
            closed.get(2, TimeUnit.SECONDS);
            var lifecycle = inOrder(compiler);
            lifecycle.verify(compiler).addCompilerListener(listener);
            lifecycle.verify(compiler).compile(source, Optional.empty());
            lifecycle.verify(compiler).removeCompilerListener(listener);
            lifecycle.verify(compiler).destroy();
            verify(classLoader).close();
        } finally {
            finishBuild.countDown();
            computer.close();
        }
    }

    @Test
    public void queuedLoadUsesTheOriginallyAcceptedSnapshotAfterAnotherBuild() throws Exception {
        CompiledProgram<ByteCode> original = compiledProgramAt(0x10);
        CompiledProgram<ByteCode> next = compiledProgramAt(0x20);
        PublishingCompiler publisher = new PublishingCompiler();
        Compiler compiler = mock(Compiler.class, org.mockito.AdditionalAnswers.delegatesTo(publisher));
        Path source = Path.of("source.asm");
        Path unchanged = Path.of("unchanged.asm");
        Optional<Path> output = Optional.of(Path.of("program.hex"));
        CompilerListener listener = message -> {};
        doNothing().when(compiler).compile(unchanged, output);
        CPU cpu = mockCpu();
        CountDownLatch resetStarted = new CountDownLatch(1);
        CountDownLatch finishReset = new CountDownLatch(1);
        doAnswer(call -> {
            resetStarted.countDown();
            assertTrue(finishReset.await(2, TimeUnit.SECONDS));
            return null;
        }).when(cpu).reset(0x10);
        AbstractCompilerContext<ByteCode> compilerOutput = new AbstractCompilerContext<>() {
            @Override
            public Class<ByteCode> getPayloadClass() {
                return ByteCode.class;
            }

            @Override
            public String getName() {
                return "Compiler program";
            }

        };
        List<CompiledProgram<ByteCode>> loaded = new ArrayList<>();
        ProgramMemory memory = mock(ProgramMemory.class);
        when(memory.canLoadProgram(any())).thenReturn(true);
        doAnswer(call -> {
            loaded.add(call.getArgument(0));
            return null;
        }).when(memory).loadProgram(any());
        compilerOutput.addCompiledProgramListener("RAM", memory);
        AbstractCompilerContext<String> textOutput = new AbstractCompilerContext<>() {
            @Override
            public Class<String> getPayloadClass() {
                return String.class;
            }

            @Override
            public String getName() {
                return "Text program";
            }
        };
        textOutput.addCompiledProgramListener("listing", new CompilerContext.CompiledProgramListener<>() {
            @Override
            public boolean canLoadProgram(CompiledProgram<String> program) {
                return "Listing".equals(program.getPayload());
            }

            @Override
            public void loadProgram(CompiledProgram<String> program) {
                fail("An execution load must only write the selected execution target");
            }
        });
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(1, "listing", textOutput, CompilerContext.class);
        contexts.register(1, compilerOutput, CompilerContext.class);
        contexts.register(2, context(cpu), CPUContext.class);

        try (VirtualComputer computer = new VirtualComputer(mock(ComputerConfig.class), plugins(
                plugin(1, pluginConfig("compiler", PLUGIN_TYPE.COMPILER), compiler),
                plugin(2, pluginConfig("cpu", PLUGIN_TYPE.CPU), cpu),
                plugin(3, pluginConfig("memory", PLUGIN_TYPE.MEMORY), memory)))) {
            computer.initialize(contexts);
            publisher.buildAction = () -> {
                publisher.publish(textOutput, new CompiledProgram<>("Listing", OptionalInt.empty(), List.of(),
                        Map.of(), List.of()));
                publisher.publish(compilerOutput, original);
            };
            VirtualComputer.PublishedProgram build = computer.compileAsync(source, output, listener)
                    .get(2, TimeUnit.SECONDS).orElseThrow();
            assertSame(original, build.getProgram().orElseThrow());
            assertTrue(build.isLoadable());
            assertEquals(Set.of("RAM", "listing"), build.getTargets().stream().filter(target -> target.enabled)
                    .map(target -> target.name).collect(java.util.stream.Collectors.toSet()));
            var unchangedPublication = computer.compileAsync(unchanged, output, listener)
                    .get(2, TimeUnit.SECONDS).orElseThrow();
            assertTrue(unchangedPublication.getProgram().isEmpty());
            assertTrue(unchangedPublication.getTargets().stream().noneMatch(target -> target.enabled));
            publisher.buildAction = () -> {};
            var noPublication = computer.compileAsync(source, output, listener)
                    .get(2, TimeUnit.SECONDS).orElseThrow();
            assertTrue(noPublication.getProgram().isEmpty());
            assertTrue(noPublication.getTargets().stream().noneMatch(target -> target.enabled));
            var firstLoad = computer.loadProgram(build, null);
            try {
                assertTrue(resetStarted.await(2, TimeUnit.SECONDS));

                var queuedLoad = computer.loadProgram(build, null);
                publisher.buildAction = () -> publisher.publish(compilerOutput, next);
                VirtualComputer.PublishedProgram nextBuild = computer.compileAsync(source, output, listener)
                        .get(2, TimeUnit.SECONDS).orElseThrow();
                finishReset.countDown();
                firstLoad.get(2, TimeUnit.SECONDS);
                queuedLoad.get(2, TimeUnit.SECONDS);

                assertEquals(List.of(original, original), loaded);
                assertSame(next, nextBuild.getProgram().orElseThrow());
                assertTrue(nextBuild.isLoadable());
                assertEquals(List.of("RAM"), nextBuild.getTargets().stream().filter(target -> target.enabled)
                        .map(target -> target.name).collect(java.util.stream.Collectors.toList()));
            } finally {
                finishReset.countDown();
            }
        }
    }

    private interface ProgramMemory extends Memory, CompilerContext.CompiledProgramListener<ByteCode> {
    }

    private static CompiledProgram<ByteCode> compiledProgramAt(int address) {
        return new CompiledProgram<>(new ByteCode(address, new byte[] {0x76}), OptionalInt.of(address),
                List.of(), Map.of(), List.of());
    }

    private static final class PublishingCompiler extends AbstractCompiler {
        private Runnable buildAction;

        private PublishingCompiler() {
            super(1L, ApplicationApi.UNAVAILABLE, PluginSettings.UNAVAILABLE);
        }

        private <C> void publish(AbstractCompilerContext<C> context, CompiledProgram<C> program) {
            publishProgram(context, program);
        }

        @Override protected void compile(Path inputPath, Path outputPath) {
            buildAction.run();
        }
        @Override public LexicalAnalyzer createLexer() { return null; }
        @Override public List<FileType> getSourceFileTypes() { return List.of(); }
        @Override public List<FileType> getOutputFileTypes() { return List.of(); }
    }

    @Test
    public void closeDestroysPluginsInReverseOrderAndClosesClassLoader() throws Exception {
        Compiler compiler = mock(Compiler.class);
        Memory memory = mock(Memory.class);
        CPU cpu = mockCpu();
        Device d1 = mock(Device.class);
        Device d2 = mock(Device.class);
        AutoCloseable classLoader = mock(AutoCloseable.class);
        ComputerConfig computerConfig = mock(ComputerConfig.class);

        VirtualComputer vc = new VirtualComputer(computerConfig, plugins(
                plugin(0L, pluginConfig("compiler", PLUGIN_TYPE.COMPILER), compiler),
                plugin(1L, pluginConfig("memory", PLUGIN_TYPE.MEMORY), memory),
                plugin(2L, pluginConfig("cpu", PLUGIN_TYPE.CPU), cpu),
                plugin(3L, pluginConfig("device-1", PLUGIN_TYPE.DEVICE), d1),
                plugin(4L, pluginConfig("device-2", PLUGIN_TYPE.DEVICE), d2)
        ), classLoader);

        vc.close();

        InOrder inOrder = inOrder(d2, d1, cpu, memory, compiler, classLoader, computerConfig);
        inOrder.verify(d2).destroy();
        inOrder.verify(d1).destroy();
        inOrder.verify(cpu).destroy();
        inOrder.verify(memory).destroy();
        inOrder.verify(compiler).destroy();
        inOrder.verify(classLoader).close();
        inOrder.verify(computerConfig).close();
    }

    @Test
    public void closeContinuesAfterDestroyFailureAndIsIdempotent() throws Exception {
        Compiler compiler = mock(Compiler.class);
        Memory memory = mock(Memory.class);
        CPU cpu = mockCpu();
        Device badDevice = mock(Device.class);
        Device goodDevice = mock(Device.class);
        AutoCloseable classLoader = mock(AutoCloseable.class);
        ComputerConfig computerConfig = mock(ComputerConfig.class);
        RuntimeException destroyFailure = new RuntimeException("boom");
        doThrow(destroyFailure).when(badDevice).destroy();

        VirtualComputer vc = new VirtualComputer(computerConfig, plugins(
                plugin(0L, pluginConfig("compiler", PLUGIN_TYPE.COMPILER), compiler),
                plugin(1L, pluginConfig("memory", PLUGIN_TYPE.MEMORY), memory),
                plugin(2L, pluginConfig("cpu", PLUGIN_TYPE.CPU), cpu),
                plugin(3L, pluginConfig("bad-device", PLUGIN_TYPE.DEVICE), badDevice),
                plugin(4L, pluginConfig("good-device", PLUGIN_TYPE.DEVICE), goodDevice)
        ), classLoader);

        assertEquals(List.of(destroyFailure), vc.closeAndReportFailures());
        assertTrue(vc.closeAndReportFailures().isEmpty());

        verify(goodDevice).destroy();
        verify(badDevice).destroy();
        verify(cpu).destroy();
        verify(memory).destroy();
        verify(compiler).destroy();
        verify(classLoader).close();
        verify(computerConfig).close();
        verifyNoMoreInteractions(classLoader, computerConfig);
    }

    private static PluginConfig pluginConfig(String id, PLUGIN_TYPE pluginType) {
        return PluginConfig.create(id, pluginType, id, "/tmp/" + id + ".jar", SchemaPoint.of(0, 0), Config.inMemory());
    }

    private static Map<File, LoadedPlugin> loadedPlugins(List<PluginConfig> pluginConfigs, List<Class<? extends Plugin>> pluginClasses) {
        Map<File, LoadedPlugin> result = new LinkedHashMap<>();
        for (int i = 0; i < pluginConfigs.size() && i < pluginClasses.size(); i++) {
            result.put(pluginConfigs.get(i).getPluginPath().toFile(), new LoadedPlugin(pluginClasses.get(i), null));
        }
        return result;
    }

    private static Map<Long, PluginMeta> plugins(PluginEntry... entries) {
        Map<Long, PluginMeta> plugins = new LinkedHashMap<>();
        for (PluginEntry entry : entries) {
            plugins.put(entry.id, entry.meta);
        }
        return plugins;
    }

    private static PluginEntry plugin(long id, PluginConfig pluginConfig, Plugin instance) {
        return new PluginEntry(id, pluginMeta(pluginConfig, instance));
    }

    private static PluginMeta pluginMeta(PluginConfig pluginConfig, Plugin instance) {
        return new PluginMeta(PluginSettings.UNAVAILABLE, instance, pluginConfig);
    }

    private static final class PluginEntry {
        private final long id;
        private final PluginMeta meta;

        private PluginEntry(long id, PluginMeta meta) {
            this.id = id;
            this.meta = meta;
        }
    }

    public static class TestCompilerPlugin implements Compiler {
        static long lastPluginId = -1;
        static ApplicationApi lastApplicationApi;
        static PluginSettings lastSettings;
        static final List<Long> destroyedIds = new ArrayList<>();
        private final long pluginId;

        public TestCompilerPlugin(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
            this.pluginId = pluginId;
            lastPluginId = pluginId;
            lastApplicationApi = applicationApi;
            lastSettings = settings;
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
        public ThrowingCompilerPlugin(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
            super(pluginId, applicationApi, settings);
            throw new IllegalArgumentException("Invalid compiler setting");
        }
    }

    public static final class NotACompilerPlugin implements Plugin {
        public NotACompilerPlugin(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {}

        @Override public void reset() {}
        @Override public void initialize() {}
        @Override public void destroy() {}
        @Override public void showSettings(JFrame parent) {}
        @Override public boolean isShowSettingsSupported() { return false; }
        @Override public boolean isAutomationSupported() { return false; }
    }

    public static final class TestMemoryPlugin implements Memory {
        public TestMemoryPlugin(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {}

        @Override public void reset() {}
        @Override public void initialize() {}
        @Override public void destroy() {}
        @Override public void showSettings(JFrame parent) {}
        @Override public boolean isShowSettingsSupported() { return false; }
    }

    public static final class BrokenCompilerPlugin implements Compiler {
        public BrokenCompilerPlugin() {} // wrong constructor

        @Override public void addCompilerListener(CompilerListener listener) {}
        @Override public void removeCompilerListener(CompilerListener listener) {}
        @Override public void compile(Path inputPath, Optional<Path> outputPath) {}
        @Override public LexicalAnalyzer createLexer() { return null; }
        @Override public List<FileType> getSourceFileTypes() { return List.of(); }
        @Override public List<FileType> getOutputFileTypes() { return List.of(); }
        @Override public void reset() {}
        @Override public void initialize() {}
        @Override public void destroy() {}
        @Override public void showSettings(JFrame parent) {}
        @Override public boolean isShowSettingsSupported() { return false; }
    }
}
