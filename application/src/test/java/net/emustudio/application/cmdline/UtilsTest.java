/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import static net.emustudio.application.TestCpu.context;
import static net.emustudio.application.TestCpu.execution;
import static net.emustudio.application.TestCpu.mockCpu;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.compilation.CompilerSession;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.gui.debugger.DebugTableImpl;
import net.emustudio.application.gui.debugger.DebuggerPanel;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.StudioFrame;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.gui.dialogs.ProgressDialog;
import net.emustudio.application.gui.framework.DialogsGui;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.ui.debugger.DebuggerColumn;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.*;

public class UtilsTest extends AbstractSwingTest {
    private static final Path WORKING_DIRECTORY = Path.of("").toAbsolutePath();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @After
    public void restoreDefaultPaths() {
        ConfigFiles.setBasePaths(WORKING_DIRECTORY, WORKING_DIRECTORY);
    }

    @Test(timeout = 10000)
    public void mainThreadStartupInitializesDebuggerWithoutReadingMemory() throws Exception {
        assertMainWindowStarts(false);
    }

    @Test(timeout = 10000)
    public void eventThreadStartupInitializesDebuggerWithoutReadingMemory() throws Exception {
        assertMainWindowStarts(true);
    }

    @Test
    public void mainWindowStartupFailureReachesCaller() {
        VirtualComputer computer = mock(VirtualComputer.class);
        IllegalStateException failure = new IllegalStateException("Startup failed");
        when(computer.getComputerConfig()).thenThrow(failure);
        AppSettings settings = new AppSettings(Config.inMemory(), false);
        DialogsGui dialogs = mock(DialogsGui.class);
        EmuStudioGui gui = new EmuStudioGui();

        InvocationTargetException thrown = assertThrows(InvocationTargetException.class, () ->
                Utils.showMainWindow(computer, mock(EmulationController.class), new CompilerSession(null, null, List.of()),
                        settings, dialogs, null, gui));

        assertSame(failure, thrown.getCause());
    }

    @SuppressWarnings("unchecked")
    private void assertMainWindowStarts(boolean fromEdt) throws Exception {
        VirtualComputer computer = mock(VirtualComputer.class);
        ComputerConfig config = mock(ComputerConfig.class);
        CPU cpu = mockCpu();
        AbstractMemoryContext<Byte> inspectionMemory = mock(AbstractMemoryContext.class,
                withSettings().useConstructor().defaultAnswer(CALLS_REAL_METHODS));
        AppSettings settings = new AppSettings(Config.inMemory(), false);
        DialogsGui dialogs = mock(DialogsGui.class);
        EmuStudioGui gui = new EmuStudioGui();
        String machineName = "Startup test";
        String mnemonicColumn = "Mnemonic";
        when(config.getName()).thenReturn(machineName);
        when(computer.getComputerConfig()).thenAnswer(invocation -> {
            assertTrue("Window must be constructed on Swing event thread", SwingUtilities.isEventDispatchThread());
            return config;
        });
        when(computer.getCPU()).thenReturn(Optional.of(cpu));
        when(cpu.getAddressSpaceSize()).thenReturn(8);
        when(cpu.getDecoder()).thenReturn(address -> DecodedInstruction.of(address, 1, "NOP", "00"));
        when(cpu.getDebuggerColumns(any())).thenAnswer(invocation -> {
            assertTrue("Table model must be initialized on Swing event thread", SwingUtilities.isEventDispatchThread());
            return List.of(DebuggerColumn.text(mnemonicColumn, address -> "NOP"));
        });
        when(inspectionMemory.getCellTypeClass()).thenReturn(Byte.class);
        when(inspectionMemory.getSize()).thenReturn(8);
        try (DebuggerSession session = new DebuggerSession(cpu, "Test CPU", context(cpu), inspectionMemory, null, new MemoryAnnotations());
             EmulationController machineExecution = spy(execution(session))) {
            doReturn(Optional.of(inspectionMemory)).when(machineExecution).getInspectionMemory();
            Callable<Void> start = () -> {
                Utils.showMainWindow(computer, machineExecution, new CompilerSession(null, null, List.of()),
                        settings, dialogs, null, gui);
                return null;
            };

            if (fromEdt) onEdt(start);
            else start.call();

            StudioFrame frame = waitForWindow(StudioFrame.class,
                    window -> ("emuStudio [" + machineName + "]").equals(window.getTitle()));
            try {
                DebuggerPanel debugger = findComponent(frame, DebuggerPanel.class, panel -> true);
                DebugTableImpl listing = findComponent(frame, DebugTableImpl.class, table -> true);
                assertTrue(onEdt(debugger::isInstructionView));
                assertEquals(mnemonicColumn, onEdt(() -> listing.getColumn(mnemonicColumn).getHeaderValue()));
                verify(inspectionMemory, never()).read(anyInt());
                verify(inspectionMemory, never()).read(anyInt(), anyInt());
                verify(inspectionMemory, never()).peek(anyInt());
                verify(dialogs, never()).showError(anyString(), anyString());

                // Publish a memory edit on Swing's event thread and observe the instruction listing.
                boolean listingUpdated = onEdt(() -> {
                    AtomicBoolean changed = new AtomicBoolean();
                    listing.getModel().addTableModelListener(event -> changed.set(true));
                    inspectionMemory.notifyMemoryContentChanged(0);
                    return changed.get();
                });

                assertTrue("The listing should update when inspection memory changes", listingUpdated);
            } finally {
                runOnEdt(frame::dispose);
            }
        }
    }

    @Test
    public void showSplashScreenDisplaysLoadingDialog() {
        ProgressDialog splash = onEdt(() -> Utils.showSplashScreen(new EmuStudioGui()));
        showDialog(splash);

        assertTrue(onEdt(splash::isShowing));
    }

    @Test
    public void exitingTheComputerChooserSelectsNothing() throws Exception {
        ConfigFiles.setBasePaths(temporaryFolder.getRoot().toPath(), WORKING_DIRECTORY);
        FutureTask<Optional<ComputerConfig>> task = openComputerChooser();

        int listed = exitComputerChooser();

        assertEquals(0, listed);
        assertFalse(task.get(5, TimeUnit.SECONDS).isPresent());
    }

    @Test
    public void configurationLoadFailureShowsErrorAndOpensAnEmptyChooser() throws Exception {
        Path configFile = temporaryFolder.newFile("config").toPath();
        ConfigFiles.setBasePaths(configFile.getParent(), WORKING_DIRECTORY);
        FutureTask<Optional<ComputerConfig>> task = openComputerChooser();

        JDialog error = waitForWindow(JDialog.class, window -> "Error".equals(window.getTitle()));
        findLabel(error, "Could not load computer configurations. Please consult log file for details.");
        triggerButton(findButton(error, "OK"));
        int listed = exitComputerChooser();

        assertEquals(0, listed);
        assertFalse(task.get(5, TimeUnit.SECONDS).isPresent());
    }

    private int exitComputerChooser() {
        JDialog chooser = waitForWindow(JDialog.class,
                window -> "emuStudio - Open virtual computer".equals(window.getTitle()));
        JList<?> configurations = findComponent(chooser, JList.class, list -> true);
        int listed = onEdt(() -> configurations.getModel().getSize());
        triggerButton(findButton(chooser, "Exit"));
        return listed;
    }

    private FutureTask<Optional<ComputerConfig>> openComputerChooser() {
        AppSettings appSettings = new AppSettings(Config.inMemory(), false);
        EmuStudioGui gui = new EmuStudioGui();
        DialogsGui dialogs = new DialogsGui(gui);

        FutureTask<Optional<ComputerConfig>> task = new FutureTask<>(
                () -> Utils.loadComputerConfigFromGui(appSettings, dialogs, gui)
        );
        Thread thread = new Thread(task, "load-computer-config-test");
        thread.setDaemon(true);
        thread.start();
        return task;
    }
}
