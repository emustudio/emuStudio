/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.automation;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.gui.dialogs.AutoDialog;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.RunStateListener;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Automatic emulation: compiles the input file, loads the program to the memory, resets the computer, runs it and reports
 * the result.
 * <p>
 * The CPU starts at the program location if it is given, else at the entry point of the loaded program.
 * In {@link RunMode#GUI_AUTO}, windows of all memories and devices which have one are shown first.
 */
public class Automation implements Runnable {
    public static final int DONT_WAIT = -1;
    private static final Logger LOGGER = LoggerFactory.getLogger("automation");

    private final Path inputFile;
    private final VirtualComputer computer;
    private final EmulationController controller;
    private final ProgramLoaders programLoaders;
    private final RunMode runMode;
    private final Dialogs dialogs;
    private final int waitForFinishMillis;
    private final OptionalInt programLocation;
    private AutoDialog progressGUI;
    private volatile boolean successful;

    /**
     * @param gui shows the progress in {@link RunMode#GUI_AUTO}
     */
    public Automation(VirtualComputer computer, EmulationController controller, ProgramLoaders programLoaders,
                      Path inputFile, RunMode runMode, GUI gui, Dialogs dialogs, int waitForFinishMillis,
                      OptionalInt programLocation) throws AutomationException {
        this.computer = Objects.requireNonNull(computer);
        this.controller = Objects.requireNonNull(controller);
        this.programLoaders = Objects.requireNonNull(programLoaders);
        this.runMode = Objects.requireNonNull(runMode);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.waitForFinishMillis = waitForFinishMillis;
        this.programLocation = Objects.requireNonNull(programLocation);

        if (inputFile != null && !Files.exists(inputFile)) {
            throw new AutomationException("Input file not found");
        }
        this.inputFile = inputFile;

        if (runMode.isGui()) {
            progressGUI = new AutoDialog(gui, controller);
        }
    }

    /**
     * @return true if the last run did not fail and the CPU did not stop because of an error. A program stopped after
     * the time limit is successful.
     */
    public boolean isSuccessful() {
        return successful;
    }

    /**
     * Executes automatic emulation. The computer must be initialized.
     */
    @Override
    public void run() {
        successful = false;
        if (progressGUI != null) {
            progressGUI.show();
        }

        LOGGER.info("Starting emulation automation...");
        LOGGER.info("Emulating computer: " + computer.getComputerConfig().getName());
        computer.getPlugins().forEach(plugin -> LOGGER.info(
                plugin.getDescriptor().getType() + ": " + plugin.getDescriptor().getTitle() +
                        ", version " + plugin.getDescriptor().getVersion()
        ));

        try {
            if (runMode.isGui()) {
                computer.getMemory().filter(Memory::isGuiSupported).ifPresent(memory -> showGui(memory, memory::showGUI));
                computer.getDevices().stream().filter(Device::isGuiSupported).forEach(device -> showGui(device, device::showGUI));
            }

            Optional<Compiler> compiler = computer.getCompiler();
            if (compiler.isPresent() && inputFile != null) {
                autoCompile(compiler.get());
                autoLoad();
            }

            Optional<CPU> cpu = computer.getCPU();
            if (cpu.isPresent()) {
                if (programLocation.isPresent()) {
                    setProgress("Program start location: " + String.format("%04Xh", programLocation.getAsInt()), false);
                    controller.setProgramStart(programLocation.getAsInt());
                }
                setProgress("Resetting computer", false);
                controller.reset().get();
                successful = autoEmulate(cpu.get());
            } else {
                successful = true;
            }
        } catch (AutomationException e) {
            LOGGER.error(e.getMessage());
            dialogs.showError(e.getMessage(), "Emulation automation");
        } catch (Exception e) {
            LOGGER.error("Error during automation", e);
            dialogs.showError("Error during automation. Please consult log file for details.", "Emulation automation");
        } finally {
            if (progressGUI != null) {
                progressGUI.close();
                progressGUI = null;
            }
        }
    }

    // A window which cannot be shown does not stop the automation
    private static void showGui(Plugin plugin, Runnable show) {
        try {
            SwingUtilities.invokeAndWait(show);
        } catch (InvocationTargetException e) {
            LOGGER.error("Cannot show the window of " + plugin.getDescriptor().getTitle(), e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void setProgress(String msg, boolean stopEnabled) {
        LOGGER.info(msg);
        if (progressGUI != null) {
            progressGUI.setAction(msg, stopEnabled);
        }
    }

    private void autoCompile(Compiler compiler) throws AutomationException {
        setProgress("Compiling input file: " + inputFile, false);
        CompilerListener reporter = new CompilerListener() {
            @Override
            public void onStart() {
                LOGGER.info("Compiler started working.");
            }

            @Override
            public void onMessage(CompilerMessage message) {
                switch (message.getType()) {
                    case ERROR:
                        LOGGER.error(message.toString());
                        break;
                    case WARNING:
                        LOGGER.warn(message.toString());
                        break;
                    default:
                        LOGGER.info(message.toString());
                        break;
                }
            }

            @Override
            public void onFinish(boolean successful) {
                LOGGER.info("Compilation finished.");
            }
        };

        List<FileType> outputTypes = compiler.getOutputFileTypes();
        if (outputTypes.isEmpty()) {
            throw new AutomationException("Compiler has no output file type");
        }
        Path outputFile = FileType.replaceExtension(
                inputFile, compiler.getSourceFileTypes(), outputTypes.get(0).getExtensions().get(0)
        );

        compiler.addCompilerListener(reporter);
        try {
            if (!compiler.compile(inputFile, outputFile)) {
                throw new AutomationException("Compile failed. Automation cannot continue.");
            }
        } finally {
            compiler.removeCompilerListener(reporter);
        }
    }

    private void autoLoad() throws AutomationException {
        setProgress("Loading the program to the memory", false);
        try {
            if (!programLoaders.loadToMemory()) {
                throw new AutomationException("The memory cannot load the program");
            }
        } catch (IOException e) {
            throw new AutomationException("The program cannot be loaded to the memory: " + e.getMessage());
        }
    }

    /**
     * @return false if the CPU stopped because of an error
     */
    private boolean autoEmulate(CPU cpu) throws Exception {
        setProgress("Running emulation...", false);

        CompletableFuture<CPU.RunState> result = new CompletableFuture<>();
        RunStateListener listener = state -> {
            if (state != CPU.RunState.STATE_RUNNING) {
                result.complete(state);
            }
        };
        controller.addRunStateListener(listener);
        CPU.RunState resultState;
        try {
            controller.start().get();
            if (progressGUI != null) {
                progressGUI.setAction("Running emulation...", true); // a stop before the start would be lost
            }
            resultState = (waitForFinishMillis == DONT_WAIT)
                    ? result.get()
                    : result.get(waitForFinishMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            LOGGER.error("Emulation did not finish in {} ms; stopping", waitForFinishMillis);
            controller.stop().get();
            resultState = controller.getRunState();
        } finally {
            controller.removeRunStateListener(listener);
        }

        switch (resultState) {
            case STATE_STOPPED_ADDR_FALLOUT:
                LOGGER.error("Address fallout");
                break;
            case STATE_STOPPED_BAD_INSTR:
                LOGGER.error("Unknown instruction");
                break;
            case STATE_STOPPED_BREAK:
                LOGGER.info("Breakpoint");
                break;
            case STATE_STOPPED_NORMAL:
                LOGGER.info("Normal stop");
                break;
            default:
                LOGGER.error("Invalid state (" + resultState + ")");
                break;
        }
        computer.findContext(cpu, CPUContext.class).ifPresent(context -> LOGGER.info(
                "Instruction location = " + String.format("0x%04X", context.getInstructionLocation())
        ));

        setProgress("Emulation completed", false);
        return resultState == CPU.RunState.STATE_STOPPED_NORMAL || resultState == CPU.RunState.STATE_STOPPED_BREAK;
    }
}
