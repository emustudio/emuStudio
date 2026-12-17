/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

import static net.emustudio.application.gui.framework.EmuStudioGui.action;

/**
 * Emulator toolbar and peripheral device actions. A null emulation controller disables execution commands.
 */
final class EmulatorActions {
    private static final Logger LOGGER = LoggerFactory.getLogger(EmulatorActions.class);
    private static final String ICONS = "/net/emustudio/application/gui/icons/";

    private EmulatorActions() {
    }

    static Action reset(EmulationController controller) {
        return action("Reset", ICONS + "reset.png", "Reset emulation", e -> {
            if (controller != null) controller.reset();
        });
    }

    static Action stop(EmulationController controller) {
        return action("Stop", ICONS + "stop.png", "Stop emulation", e -> {
            if (controller != null) controller.stop();
        });
    }

    static Action pause(EmulationController controller, Runnable updateStatus) {
        Objects.requireNonNull(updateStatus);
        return action("Pause", ICONS + "pause.png", "Pause emulation", e -> {
            if (controller == null) return;
            boolean timedRunning = controller.isTimedRunning();
            controller.pause().thenRun(() -> {
                if (timedRunning) SwingUtilities.invokeLater(updateStatus);
            });
        });
    }

    static Action run(EmulationController controller, JTable debugTable) {
        Objects.requireNonNull(debugTable);
        return action("Run", ICONS + "run.png", "Run emulation", e -> {
            if (controller == null) return;
            debugTable.setEnabled(false);
            controller.start();
        });
    }

    static Action runTimed(EmulationController controller, Dialogs dialogs) {
        Objects.requireNonNull(dialogs);
        return action("Run timed...", ICONS + "run-timed.png", "Run \"timed\" emulation", e -> {
            if (controller == null) return;
            try {
                dialogs.readInteger("Enter time slice in milliseconds:", "Timed emulation", 500)
                        .ifPresent(sliceMillis -> controller.step(sliceMillis, TimeUnit.MILLISECONDS));
            } catch (NumberFormatException ex) {
                dialogs.showError("Invalid number format", "Timed emulation");
            }
        });
    }

    static Action step(EmulationController controller, Runnable completed) {
        return action("Step", ICONS + "step.png", "Step forward", e -> {
            if (controller != null) controller.step().thenRun(() -> SwingUtilities.invokeLater(completed));
        });
    }

    static Action stepBack(VirtualComputer computer, EmulationController controller, DebugTableModel debugTableModel,
                           Runnable refreshDebugTable) {
        Objects.requireNonNull(computer);
        Objects.requireNonNull(debugTableModel);
        Objects.requireNonNull(refreshDebugTable);
        return action("Move PC Back", ICONS + "step-back.png",
                "Move program counter backward (registers and memory remain unchanged)", e -> {
                    if (controller == null) return;
                    computer.getCPU().ifPresent(cpu -> {
                        if (controller.cpuContext().getInstructionLocation() > 0) {
                            int address = debugTableModel.guessPreviousInstructionLocation();
                            controller.runWhilePaused(() -> cpu.setInstructionLocation(address))
                                    .thenRun(() -> SwingUtilities.invokeLater(refreshDebugTable));
                        }
                    });
                });
    }

    static Action jump(VirtualComputer computer, Dialogs dialogs, Runnable refreshDebugTable) {
        Objects.requireNonNull(computer);
        Objects.requireNonNull(dialogs);
        Objects.requireNonNull(refreshDebugTable);
        return action("Jump...", ICONS + "jump.png", "Jump to address", e ->
                computer.getCPU().ifPresentOrElse(cpu -> {
                    try {
                        dialogs.readInteger("Memory address:", "Jump to address", 0).ifPresent(address -> {
                            if (cpu.setInstructionLocation(address)) refreshDebugTable.run();
                            else dialogs.showError("Invalid memory address (please check memory size)", "Jump to address");
                        });
                    } catch (NumberFormatException ex) {
                        dialogs.showError("Invalid address format", "Jump to address");
                    }
                }, () -> dialogs.showInfo("CPU is not set", "Jump to address")));
    }

    static Action jumpToBeginning(VirtualComputer computer, Runnable refreshDebugTable) {
        Objects.requireNonNull(computer);
        Objects.requireNonNull(refreshDebugTable);
        return action("Jump to beginning", ICONS + "jump-to-beginning.png", "Jump to beginning", e ->
                computer.getCPU().ifPresent(cpu -> {
                    cpu.setInstructionLocation(0);
                    refreshDebugTable.run();
                }));
    }

    static Action breakpoint(Runnable showDialog) {
        Objects.requireNonNull(showDialog);
        return action("Set breakpoint...", ICONS + "breakpoints.png", "Set breakpoint...", e -> showDialog.run());
    }

    static Action showMemory(JFrame parent, VirtualComputer computer, Dialogs dialogs) {
        Objects.requireNonNull(parent);
        Objects.requireNonNull(computer);
        Objects.requireNonNull(dialogs);
        return action("Show memory...", ICONS + "grid.png", "Show operating memory", e ->
                computer.getMemory()
                        .filter(Memory::isShowSettingsSupported)
                        .ifPresentOrElse(
                                memory -> memory.showSettings(parent),
                                () -> dialogs.showInfo("Memory GUI is not supported", "Show Memory")));
    }

    static Action showDevice(JFrame parent, VirtualComputer computer, Dialogs dialogs, Supplier<Integer> selectedIndex) {
        return deviceAction("Show device...", "Show device", "Cannot show device.", Device::showGUI,
                parent, computer, dialogs, selectedIndex);
    }

    static Action showDeviceSettings(JFrame parent, VirtualComputer computer, Dialogs dialogs,
                                     Supplier<Integer> selectedIndex) {
        return deviceAction("Show settings...", "Show device settings", "Cannot show device settings.",
                Device::showSettings, parent, computer, dialogs, selectedIndex);
    }

    private static Action deviceAction(String name, String title, String failure, BiConsumer<Device, JFrame> show,
                                       JFrame parent, VirtualComputer computer, Dialogs dialogs,
                                       Supplier<Integer> selectedIndex) {
        Objects.requireNonNull(parent);
        Objects.requireNonNull(computer);
        Objects.requireNonNull(dialogs);
        Objects.requireNonNull(selectedIndex);
        Action action = action(name, null, null, e -> {
            try {
                int i = selectedIndex.get();
                if (i == -1) dialogs.showError("Device has to be selected!", title);
                else show.accept(computer.getDevices().get(i), parent);
            } catch (Exception ex) {
                LOGGER.error(failure, ex);
                dialogs.showError("Unexpected error. Please see log file for details", title);
            }
        });
        action.setEnabled(selectedIndex.get() != -1);
        return action;
    }
}
