/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.automation;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.PluginWindows;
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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class AutomationTest {
    private static final List<String> STORE_PROGRAM = List.of("mvi a, 2ah", "sta 10h", "hlt");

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

        Automation automation = automation(loaders, source(STORE_PROGRAM), OptionalInt.empty());
        automation.run();

        assertTrue(automation.isSuccessful());
        verify(dialogs, never()).showError(anyString(), anyString());
        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, controller.getRunState());
        assertEquals(0x2A, (byte) memory().read(0x10));
    }

    @Test
    public void testProgramLocationOverridesTheEntryPoint() throws Exception {
        ProgramLoaders loaders = initialize(true);
        List<String> program = new ArrayList<>(List.of("hlt"));
        program.addAll(STORE_PROGRAM);

        automation(loaders, source(program), OptionalInt.of(1)).run();

        verify(dialogs, never()).showError(anyString(), anyString());
        assertEquals(0x2A, (byte) memory().read(0x10));
    }

    @Test
    public void testAutomationStopsIfTheMemoryCannotLoadTheProgram() throws Exception {
        ProgramLoaders loaders = initialize(false);

        Automation automation = automation(loaders, source(STORE_PROGRAM), OptionalInt.empty());
        automation.run();

        assertFalse(automation.isSuccessful());
        verify(dialogs).showError("The memory cannot load the program", "Emulation automation");
        assertEquals(0, (byte) memory().read(0x10));
    }

    @Test
    public void testAutomationFailsIfTheCpuStopsAtUnknownInstruction() throws Exception {
        ProgramLoaders loaders = initialize(true);

        Automation automation = automation(loaders, source(List.of("db 08h")), OptionalInt.empty());
        automation.run();

        assertEquals(CPU.RunState.STATE_STOPPED_BAD_INSTR, controller.getRunState());
        assertFalse(automation.isSuccessful());
    }

    @Test
    public void testOutputFormatSelectsTheOutputFile() throws Exception {
        ProgramLoaders loaders = initialize(true);

        automation(loaders, source(STORE_PROGRAM), OptionalInt.empty(), "BIN").run();

        assertTrue(Files.exists(folder.getRoot().toPath().resolve("program.bin")));
        assertFalse(Files.exists(folder.getRoot().toPath().resolve("program.hex")));
        assertEquals(0x2A, (byte) memory().read(0x10));
    }

    @Test
    public void testUnusableOutputFormatIsRefused() throws Exception {
        ProgramLoaders loaders = initialize(true);
        Path source = source(STORE_PROGRAM);

        assertThrows(AutomationException.class, () -> automation(loaders, source, OptionalInt.empty(), "wav"));
        assertThrows(AutomationException.class, () -> automation(loaders, null, OptionalInt.empty(), "bin"));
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
        return automation(loaders, source, programLocation, null);
    }

    private Automation automation(ProgramLoaders loaders, Path source, OptionalInt programLocation, String format)
            throws Exception {
        return new Automation(computer, controller, loaders, source, RunMode.CLI_AUTO, new PluginWindows(Display.NONE), dialogs, 5000, programLocation, format);
    }

    private Path source(List<String> lines) throws Exception {
        return Files.write(folder.getRoot().toPath().resolve("program.asm"), lines);
    }

    @SuppressWarnings("unchecked")
    private MemoryContext<Byte> memory() {
        return computer.findContext(computer.getMemory().orElseThrow(), MemoryContext.class).orElseThrow();
    }
}
