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
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.emustudio.application.compilation;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.ProgramLoader;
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
import java.util.stream.Collectors;

import static net.emustudio.application.virtualcomputer.TestPlugins.apiFactory;
import static net.emustudio.application.virtualcomputer.TestPlugins.computer;
import static org.junit.Assert.*;

public class ProgramLoadersTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final EmulationController controller = new EmulationController();
    private final List<Integer> programStarts = new ArrayList<>();
    private ComputerConfig config;
    private VirtualComputer computer;
    private ProgramLoaders loaders;

    @Before
    public void setUp() throws Exception {
        config = computer(folder.getRoot().toPath());
        computer = VirtualComputer.create(config, apiFactory(controller), RunMode.GUI);
        loaders = new ProgramLoaders(programStarts::add);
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
        assertTrue(compile("01", "2A"));

        List<ProgramLoaders.Target> targets = loaders.getTargets();
        assertEquals(List.of("memory"), labels(targets));
        assertTrue(targets.get(0).isMemory());

        targets.get(0).load();
        assertEquals(1, (byte) memory().read(0));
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
        assertTrue(compile("00"));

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
        assertTrue(compile("00"));
        List<ProgramLoaders.Target> targets = loaders.getTargets();

        IOException full = assertThrows(IOException.class, () -> targets.get(1).load());
        assertEquals("The disk is full", full.getMessage());
        IOException buggy = assertThrows(IOException.class, () -> targets.get(2).load());
        assertTrue(buggy.getMessage(), buggy.getMessage().contains("bug"));
        assertTrue(programStarts.isEmpty());
    }

    @Test
    public void testNothingIsOfferedWithoutProgram() throws Exception {
        assertTrue(loaders.getTargets().isEmpty());

        assertTrue(compile("00"));
        assertFalse(compile("zz"));
        assertTrue(loaders.getTargets().isEmpty());
        assertFalse(loaders.loadToMemory());
    }

    @Test
    public void testLoadToMemoryUsesOnlyLoadersOfTheMemory() throws Exception {
        FakeLoader deviceLoader = new FakeLoader(true);
        context().addProgramLoader("device", deviceLoader);
        loaders.initialized(computer.getDevices().get(0));
        assertTrue(compile("01", "2A"));

        assertTrue(loaders.loadToMemory());
        assertEquals(0x2A, (byte) memory().read(1));
        assertEquals(0, deviceLoader.loads);
        assertEquals(List.of(0), programStarts);
    }

    @Test
    public void testLoadersAddedOutsideInitializationDoNotBelongToTheMemory() throws Exception {
        ProgramLoaders late = new ProgramLoaders(programStarts::add);
        late.attach(computer);
        assertTrue(compile("00"));

        assertEquals(List.of("memory"), labels(late.getTargets()));
        assertFalse(late.getTargets().get(0).isMemory());
        assertFalse(late.loadToMemory());
    }

    private boolean compile(String... lines) throws IOException {
        Path source = folder.getRoot().toPath().resolve("program.exs");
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
