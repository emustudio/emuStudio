/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import org.junit.Test;

import javax.swing.Action;
import javax.swing.JFrame;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class EmulatorActionsTest {
    private static final String JUMP = "Jump to address";

    private final JFrame parent = mock(JFrame.class);
    private final Dialogs dialogs = mock(Dialogs.class);
    private final CPU cpu = mock(CPU.class);
    private final VirtualComputer computer = mock(VirtualComputer.class);
    private final EmulationController emulation = mock(EmulationController.class);
    private final AtomicInteger refreshes = new AtomicInteger();

    @Test
    public void jumpWithoutCpuExplainsThatCpuIsMissing() {
        when(computer.getCPU()).thenReturn(Optional.empty());

        EmulatorActions.jump(computer, dialogs, refreshes::incrementAndGet).actionPerformed(null);

        verify(dialogs).showInfo("CPU is not set", JUMP);
    }

    @Test
    public void jumpRejectsMalformedAndOutOfRangeAddresses() {
        when(computer.getCPU()).thenReturn(Optional.of(cpu));
        when(dialogs.readInteger("Memory address:", JUMP, 0))
                .thenThrow(new NumberFormatException("0xZZ"))
                .thenReturn(Optional.of(0x10000));
        Action jump = EmulatorActions.jump(computer, dialogs, refreshes::incrementAndGet);

        jump.actionPerformed(null);
        jump.actionPerformed(null);

        verify(dialogs).showError("Invalid address format", JUMP);
        verify(dialogs).showError("Invalid memory address (please check memory size)", JUMP);
        assertEquals(0, refreshes.get());
    }

    @Test
    public void jumpToValidAddressRefreshesDebugTable() {
        when(computer.getCPU()).thenReturn(Optional.of(cpu));
        when(dialogs.readInteger("Memory address:", JUMP, 0)).thenReturn(Optional.of(7));
        when(cpu.setInstructionLocation(7)).thenReturn(true);

        EmulatorActions.jump(computer, dialogs, refreshes::incrementAndGet).actionPerformed(null);

        assertEquals(1, refreshes.get());
    }

    @Test
    public void jumpToBeginningMovesPcToZeroAndRefreshes() {
        when(computer.getCPU()).thenReturn(Optional.of(cpu));

        EmulatorActions.jumpToBeginning(computer, refreshes::incrementAndGet).actionPerformed(null);

        verify(cpu).setInstructionLocation(0);
        assertEquals(1, refreshes.get());
    }

    @Test
    public void runResetAndStopDriveTheEmulationOnlyWhenOneExists() {
        JTable listing = new JTable();
        JTable idleListing = new JTable();

        perform(EmulatorActions.run(emulation, listing), EmulatorActions.reset(emulation), EmulatorActions.stop(emulation));
        perform(EmulatorActions.run(null, idleListing), EmulatorActions.reset(null), EmulatorActions.stop(null));

        assertFalse(listing.isEnabled());
        assertTrue(idleListing.isEnabled());
        verify(emulation).start();
        verify(emulation).reset();
        verify(emulation).stop();
    }

    @Test
    public void stepBackMovesPcToGuessedPreviousInstructionAndRefreshes() {
        DebugTableModel debugTable = mock(DebugTableModel.class);
        when(debugTable.guessPreviousInstructionLocation()).thenReturn(6);
        pausedCpuAt(10);

        EmulatorActions.stepBack(computer, emulation, debugTable, refreshes::incrementAndGet).actionPerformed(null);
        flushEdt();

        verify(cpu).setInstructionLocation(6);
        assertEquals(1, refreshes.get());
    }

    @Test
    public void stepBackDoesNothingAtAddressZero() {
        pausedCpuAt(0);

        EmulatorActions.stepBack(computer, emulation, mock(DebugTableModel.class), refreshes::incrementAndGet).actionPerformed(null);
        flushEdt();

        verify(cpu, never()).setInstructionLocation(anyInt());
        assertEquals(0, refreshes.get());
    }

    @Test
    public void pauseRefreshesStatusOnlyAfterTimedRun() {
        when(emulation.isTimedRunning()).thenReturn(false, true);
        when(emulation.pause()).thenReturn(CompletableFuture.completedFuture(CPU.RunState.STATE_STOPPED_BREAK));
        Action pause = EmulatorActions.pause(emulation, refreshes::incrementAndGet);

        pause.actionPerformed(null);
        pause.actionPerformed(null);
        flushEdt();

        assertEquals(1, refreshes.get());
    }

    @Test
    public void timedRunStepsForEnteredSliceAndRejectsMalformedNumber() {
        when(dialogs.readInteger("Enter time slice in milliseconds:", "Timed emulation", 500))
                .thenReturn(Optional.of(250))
                .thenThrow(new NumberFormatException("fast"));
        Action runTimed = EmulatorActions.runTimed(emulation, dialogs);

        runTimed.actionPerformed(null);
        runTimed.actionPerformed(null);

        verify(emulation).step(250, TimeUnit.MILLISECONDS);
        verify(dialogs).showError("Invalid number format", "Timed emulation");
    }

    @Test
    public void deviceActionsRequireSelectedDevice() {
        Action showGui = EmulatorActions.showDevice(parent, computer, dialogs, () -> -1);
        Action showSettings = EmulatorActions.showDeviceSettings(parent, computer, dialogs, () -> -1);

        showGui.actionPerformed(null);
        showSettings.actionPerformed(null);

        assertFalse(showGui.isEnabled() || showSettings.isEnabled());
        verify(dialogs).showError("Device has to be selected!", "Show device");
        verify(dialogs).showError("Device has to be selected!", "Show device settings");
    }

    @Test
    public void deviceActionsReportDeviceFailures() {
        Device device = mock(Device.class);
        doThrow(new IllegalStateException("no GUI")).when(device).showGUI(parent);
        doThrow(new IllegalStateException("no settings")).when(device).showSettings(parent);
        when(computer.getDevices()).thenReturn(List.of(device));

        EmulatorActions.showDevice(parent, computer, dialogs, () -> 0).actionPerformed(null);
        EmulatorActions.showDeviceSettings(parent, computer, dialogs, () -> 0).actionPerformed(null);

        verify(dialogs).showError("Unexpected error. Please see log file for details", "Show device");
        verify(dialogs).showError("Unexpected error. Please see log file for details", "Show device settings");
    }

    @Test
    public void showMemoryOpensMemorySettingsOrExplainsTheyAreUnsupported() {
        Memory memory = mock(Memory.class);
        when(memory.isShowSettingsSupported()).thenReturn(true, false);
        when(computer.getMemory()).thenReturn(Optional.of(memory));
        Action showMemory = EmulatorActions.showMemory(parent, computer, dialogs);

        showMemory.actionPerformed(null);
        showMemory.actionPerformed(null);

        verify(memory).showSettings(parent);
        verify(dialogs).showInfo("Memory GUI is not supported", "Show Memory");
    }

    private static void perform(Action... actions) {
        for (Action action : actions) {
            action.actionPerformed(null);
        }
    }

    private void pausedCpuAt(int address) {
        CPUContext context = mock(CPUContext.class);
        when(context.getInstructionLocation()).thenReturn(address);
        when(computer.getCPU()).thenReturn(Optional.of(cpu));
        when(emulation.cpuContext()).thenReturn(context);
        when(emulation.runWhilePaused(any())).thenAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return CompletableFuture.completedFuture(null);
        });
    }

    private static void flushEdt() {
        try {
            SwingUtilities.invokeAndWait(() -> {
            });
        } catch (InterruptedException | InvocationTargetException e) {
            throw new AssertionError(e);
        }
    }
}
