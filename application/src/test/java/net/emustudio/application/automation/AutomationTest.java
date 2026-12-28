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
package net.emustudio.application.automation;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.ui.Dialogs;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.Mockito;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

import static net.emustudio.application.virtualcomputer.TestPlugins.apiFactory;
import static net.emustudio.application.virtualcomputer.TestPlugins.computer;
import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class AutomationTest {
    // load a = 2A; store a to 10; halt
    private static final List<String> STORE_PROGRAM = List.of("01", "2A", "04", "10", "00");

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final EmulationController controller = new EmulationController();
    private final Dialogs dialogs = Mockito.mock(Dialogs.class);
    private ComputerConfig config;
    private VirtualComputer computer;

    @Before
    public void setUp() throws Exception {
        config = computer(folder.getRoot().toPath());
        computer = VirtualComputer.create(config, apiFactory(controller), RunMode.CLI_AUTO);
    }

    @After
    public void tearDown() {
        computer.close();
        controller.close();
        config.close();
    }

    @Test
    public void testCompiledProgramIsLoadedToMemoryAndRun() throws Exception {
        ProgramLoaders loaders = initialize(true);

        automation(loaders, source(STORE_PROGRAM), OptionalInt.empty()).run();

        verify(dialogs, never()).showError(anyString(), anyString());
        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, controller.getRunState());
        assertEquals(0x2A, (byte) memory().read(0x10));
    }

    @Test
    public void testProgramLocationOverridesTheEntryPoint() throws Exception {
        ProgramLoaders loaders = initialize(true);
        List<String> program = new ArrayList<>(List.of("00"));
        program.addAll(STORE_PROGRAM);

        automation(loaders, source(program), OptionalInt.of(1)).run();

        verify(dialogs, never()).showError(anyString(), anyString());
        assertEquals(0x2A, (byte) memory().read(0x10));
    }

    @Test
    public void testAutomationStopsIfTheMemoryCannotLoadTheProgram() throws Exception {
        ProgramLoaders loaders = initialize(false);

        automation(loaders, source(STORE_PROGRAM), OptionalInt.empty()).run();

        verify(dialogs).showError("The memory cannot load the program", "Emulation automation");
        assertEquals(0, (byte) memory().read(0x10));
    }

    /**
     * @param ownLoaders whether the loaders learn which plugin added them
     */
    private ProgramLoaders initialize(boolean ownLoaders) throws Exception {
        ProgramLoaders loaders = new ProgramLoaders(controller::setProgramStart);
        if (ownLoaders) {
            loaders.attach(computer);
        }
        computer.initialize(plugin -> loaders.initialized(plugin.getInstance()));
        if (!ownLoaders) {
            loaders.attach(computer);
        }
        controller.attach(computer.getCPU().orElseThrow(), computer.getMemory().orElse(null), computer.getDevices());
        controller.reset().join();
        return loaders;
    }

    private Automation automation(ProgramLoaders loaders, Path source, OptionalInt programLocation) throws Exception {
        return new Automation(computer, controller, loaders, source, RunMode.CLI_AUTO, dialogs, 5000, programLocation);
    }

    private Path source(List<String> lines) throws Exception {
        return Files.write(folder.getRoot().toPath().resolve("program.exs"), lines);
    }

    @SuppressWarnings("unchecked")
    private MemoryContext<Byte> memory() {
        return computer.findContext(computer.getMemory().orElseThrow(), MemoryContext.class).orElseThrow();
    }
}
