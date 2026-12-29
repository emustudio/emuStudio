/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.compilation;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.ProgramLoader;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static net.emustudio.application.virtualcomputer.TestPlugins.apiFactory;
import static net.emustudio.application.virtualcomputer.TestPlugins.computer;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ProgramLoadersTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final List<Integer> programStarts = new ArrayList<>();
    private final EmulationController controller = new EmulationController() {
        @Override
        public void setProgramStart(int address) {
            super.setProgramStart(address);
            programStarts.add(address);
        }
    };
    private ComputerConfig config;
    private VirtualComputer computer;
    private ProgramLoaders loaders;

    @Before
    public void setUp() throws Exception {
        config = computer(folder.getRoot().toPath());
        computer = VirtualComputer.create(config, apiFactory(controller), RunMode.GUI);
        loaders = new ProgramLoaders(controller);
        loaders.attach(computer);
        computer.initialize(plugin -> loaders.initialized(plugin.getInstance()));
    }

    @After
    public void tearDown() {
        computer.close();
        controller.close();
        config.close();
    }

    @Test
    public void testMemoryLoadsTheProgramAndSetsItsStart() throws Exception {
        assertTrue(compile("mvi a, 2ah"));

        List<ProgramLoaders.Target> targets = loaders.getTargets();
        assertEquals(List.of("memory"), labels(targets));
        assertTrue(targets.get(0).isMemory());

        targets.get(0).load();
        assertEquals(0x3E, (byte) memory().read(0));
        assertEquals(0x2A, (byte) memory().read(1));
        assertEquals(List.of(0), programStarts);
    }

    @Test
    public void testOnlyLoadersWhichCanLoadAreOfferedInOrder() throws Exception {
        context().addProgramLoader("first", new FakeLoader(true));
        context().addProgramLoader("refusing", new FakeLoader(false));
        context().addProgramLoader("broken", new FakeLoader(true) {
            @Override
            public boolean canLoad(CompiledProgram<Object> program) {
                throw new IllegalStateException("bug");
            }
        });
        context().addProgramLoader("second", new FakeLoader(true));
        assertTrue(compile("hlt"));

        List<ProgramLoaders.Target> targets = loaders.getTargets();
        assertEquals(List.of("memory", "first", "second"), labels(targets));
        assertEquals(List.of(true, false, false),
                targets.stream().map(ProgramLoaders.Target::isMemory).collect(Collectors.toList()));
    }

    @Test
    public void testLoaderFailureIsReportedWithoutChangingTheProgramStart() throws Exception {
        context().addProgramLoader("full", new FakeLoader(true) {
            @Override
            public void load(CompiledProgram<Object> program) throws IOException {
                throw new IOException("The disk is full");
            }
        });
        context().addProgramLoader("buggy", new FakeLoader(true) {
            @Override
            public void load(CompiledProgram<Object> program) {
                throw new IllegalStateException("bug");
            }
        });
        assertTrue(compile("hlt"));
        List<ProgramLoaders.Target> targets = loaders.getTargets();

        IOException full = assertThrows(IOException.class, () -> targets.get(1).load());
        assertEquals("The disk is full", full.getMessage());
        IOException buggy = assertThrows(IOException.class, () -> targets.get(2).load());
        assertTrue(buggy.getMessage(), buggy.getMessage().contains("bug"));
        assertTrue(programStarts.isEmpty());
    }

    @Test
    public void testOnlyMemoryLoadersPauseTheRunningCpu() throws Exception {
        CountDownLatch pauseRequested = new CountDownLatch(1);
        CPU cpu = mock(CPU.class);
        when(cpu.run()).thenAnswer(invocation -> {
            pauseRequested.await();
            return CPU.RunState.STATE_STOPPED_BREAK;
        });
        doAnswer(invocation -> {
            pauseRequested.countDown();
            return null;
        }).when(cpu).pause();
        controller.attach(cpu, null, List.of());
        List<CPU.RunState> states = new ArrayList<>();
        ProgramLoader<Object> stateLoader = new FakeLoader(true) {
            @Override
            public void load(CompiledProgram<Object> program) {
                states.add(controller.getRunState());
            }
        };
        context().addProgramLoader("device", stateLoader);
        loaders.initialized(computer.getDevices().get(0));
        context().addProgramLoader("other memory", new FakeLoader(true) {
            @Override
            public void load(CompiledProgram<Object> program) throws IOException {
                stateLoader.load(program);
            }
        });
        loaders.initialized(computer.getMemory().orElseThrow());
        assertTrue(compile("hlt"));
        List<ProgramLoaders.Target> targets = loaders.getTargets();
        controller.start().get(5, TimeUnit.SECONDS);

        targets.get(1).load();
        targets.get(2).load();

        assertEquals(List.of(CPU.RunState.STATE_RUNNING, CPU.RunState.STATE_STOPPED_BREAK), states);
    }

    @Test
    public void testNothingIsOfferedWithoutProgram() throws Exception {
        assertTrue(loaders.getTargets().isEmpty());

        assertTrue(compile("hlt"));
        assertFalse(compile("mvi a"));
        assertTrue(loaders.getTargets().isEmpty());
        assertFalse(loaders.loadToMemory());
    }

    @Test
    public void testLoadToMemoryUsesOnlyLoadersOfTheMemory() throws Exception {
        FakeLoader deviceLoader = new FakeLoader(true);
        context().addProgramLoader("device", deviceLoader);
        loaders.initialized(computer.getDevices().get(0));
        assertTrue(compile("mvi a, 2ah"));

        assertTrue(loaders.loadToMemory());
        assertEquals(0x2A, (byte) memory().read(1));
        assertEquals(0, deviceLoader.loads);
        assertEquals(List.of(0), programStarts);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testProgramWithoutEntryPointStartsAtZero() throws Exception {
        CompilerContext<Object> compilerContext = mock(CompilerContext.class);
        when(compilerContext.getProgramLoaders()).thenReturn(Map.of(), Map.of(new FakeLoader(true), "memory"));
        Path output = Path.of("program.hex");
        when(compilerContext.getCompiledProgram()).thenReturn(
                Optional.of(new CompiledProgram<>("", output, OptionalInt.of(5))),
                Optional.of(new CompiledProgram<>("", output, OptionalInt.empty()))
        );
        VirtualComputer other = mock(VirtualComputer.class);
        when(other.getCompiler()).thenReturn(computer.getCompiler());
        when(other.getMemory()).thenReturn(computer.getMemory());
        when(other.findContext(any(), eq(CompilerContext.class))).thenReturn(Optional.of(compilerContext));
        loaders.attach(other);
        loaders.initialized(computer.getMemory().orElseThrow());

        loaders.getTargets().get(0).load();
        loaders.getTargets().get(0).load();
        assertEquals(List.of(5, 0), programStarts);
    }

    @Test
    public void testLoadersAddedOutsideInitializationDoNotBelongToTheMemory() throws Exception {
        ProgramLoaders late = new ProgramLoaders(controller);
        late.attach(computer);
        assertTrue(compile("hlt"));

        assertEquals(List.of("memory"), labels(late.getTargets()));
        assertFalse(late.getTargets().get(0).isMemory());
        assertFalse(late.loadToMemory());
    }

    private boolean compile(String... lines) throws IOException {
        Path source = folder.getRoot().toPath().resolve("program.asm");
        Files.write(source, List.of(lines));
        Compiler compiler = computer.getCompiler().orElseThrow();
        return compiler.compile(source, folder.getRoot().toPath().resolve("program.hex"));
    }

    @SuppressWarnings("unchecked")
    private CompilerContext<Object> context() {
        Compiler compiler = computer.getCompiler().orElseThrow();
        return computer.findContext(compiler, CompilerContext.class).orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private MemoryContext<Byte> memory() {
        return computer.findContext(computer.getMemory().orElseThrow(), MemoryContext.class).orElseThrow();
    }

    private static List<String> labels(List<ProgramLoaders.Target> targets) {
        return targets.stream().map(ProgramLoaders.Target::getLabel).collect(Collectors.toList());
    }

    private static class FakeLoader implements ProgramLoader<Object> {
        private final boolean canLoad;
        private int loads;

        FakeLoader(boolean canLoad) {
            this.canLoad = canLoad;
        }

        @Override
        public boolean canLoad(CompiledProgram<Object> program) {
            return canLoad;
        }

        @Override
        public void load(CompiledProgram<Object> program) throws IOException {
            loads++;
        }
    }
}
