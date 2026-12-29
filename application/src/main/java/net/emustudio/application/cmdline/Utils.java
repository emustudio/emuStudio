/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.FileAppender;
import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.automation.SharedConsole;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.debugging.DebuggerState;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.ui.ExtendedDialogs;
import net.emustudio.application.ui.NoGuiDialogsImpl;
import net.emustudio.application.gui.dialogs.LoadingDialog;
import net.emustudio.application.gui.dialogs.OpenComputerDialog;
import net.emustudio.application.gui.studio.StudioFrame;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.swing.SwingDisplay;
import net.emustudio.application.virtualcomputer.InvalidPluginException;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import org.slf4j.ILoggerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

public class Utils {
    private static final Logger LOGGER = LoggerFactory.getLogger(Runner.class);

    public static AppSettings loadAppSettings(RunMode runMode) throws IOException {
        Path configFile = ConfigFiles.getConfigBasePath().resolve("emuStudio.toml");
        if (Files.notExists(configFile)) {
            LOGGER.warn("No configuration file found; creating empty one");
            Files.createDirectories(configFile.getParent());
            Files.createFile(configFile);
        }

        return AppSettings.fromFile(configFile, runMode);
    }

    /**
     * Moves the log from the standard output to the standard error output, so that the standard output carries only the
     * output of plugins.
     */
    @SuppressWarnings("unchecked")
    public static void moveLogToStandardError() {
        ILoggerFactory factory = LoggerFactory.getILoggerFactory();
        if (!(factory instanceof LoggerContext)) {
            return;
        }
        for (ch.qos.logback.classic.Logger logger : ((LoggerContext) factory).getLoggerList()) {
            logger.iteratorForAppenders().forEachRemaining(appender -> {
                if (appender instanceof ConsoleAppender) {
                    ConsoleAppender<ILoggingEvent> console = (ConsoleAppender<ILoggingEvent>) appender;
                    console.stop();
                    console.setTarget("System.err");
                    console.start();
                }
            });
        }
    }

    /**
     * Moves the log from the console to a file, so that it does not break a text user interface.
     *
     * @param file log file; the log is appended to it
     */
    public static void moveLogToFile(Path file) {
        ILoggerFactory factory = LoggerFactory.getILoggerFactory();
        if (!(factory instanceof LoggerContext)) {
            return;
        }
        LoggerContext context = (LoggerContext) factory;
        PatternLayoutEncoder encoder = new PatternLayoutEncoder();
        encoder.setContext(context);
        encoder.setPattern("%date [%level][%logger{10}] %msg%n");
        encoder.start();
        FileAppender<ILoggingEvent> fileAppender = new FileAppender<>();
        fileAppender.setContext(context);
        fileAppender.setName("TERMINAL");
        fileAppender.setFile(file.toString());
        fileAppender.setEncoder(encoder);
        fileAppender.start();

        for (ch.qos.logback.classic.Logger logger : context.getLoggerList()) {
            List<Appender<ILoggingEvent>> consoles = new ArrayList<>();
            logger.iteratorForAppenders().forEachRemaining(appender -> {
                if (appender instanceof ConsoleAppender) {
                    consoles.add(appender);
                }
            });
            consoles.forEach(appender -> {
                logger.detachAppender(appender);
                appender.stop();
            });
        }
        context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).addAppender(fileAppender);
    }

    /**
     * Loads and initializes a computer. The controller then controls its CPU, and the computer is reset.
     * In automation, plugins share the standard input and output, and their dialogs are only logged.
     *
     * @param annotations    annotations of the computer; empty
     * @param debugging      debugging of the computer; new
     * @param programLoaders program loaders of the computer; new
     * @param windows        windows of the plugins; new. They are closed before the plugins are destroyed.
     *
     * @return initialized computer
     * @throws InvalidPluginException        if a plugin cannot be loaded or created
     * @throws PluginInitializationException if a plugin cannot be initialized, or does not support automation in it
     */
    public static VirtualComputer loadComputer(
            AppSettings appSettings,
            ComputerConfig computerConfig,
            ExtendedDialogs dialogs,
            EmulationController controller,
            AnnotationStore annotations,
            DebuggingImpl debugging,
            ProgramLoaders programLoaders,
            PluginWindows windows
    ) throws InvalidPluginException, PluginInitializationException {
        RunMode runMode = appSettings.getRunMode();
        SharedConsole console = runMode.isAutomation() ? SharedConsole.standard() : null;
        Dialogs pluginDialogs = runMode.isAutomation() ? new NoGuiDialogsImpl() : dialogs;
        VirtualComputer computer = VirtualComputer.create(
                computerConfig,
                (pluginId, descriptor, contextPool, windowOptions) -> new ApplicationApiImpl(
                        runMode, contextPool, controller, annotations.forPlugin(pluginId), debugging, pluginDialogs,
                        windows.forPlugin(windowOptions), (console != null) ? console.forPlugin() : null
                ),
                runMode
        );
        computer.beforeDestroy(windows::closeAll);
        try {
            Optional<CPU> cpu = computer.getCPU();
            cpu.ifPresent(c -> computer.findContext(c, CPUContext.class)
                    .ifPresent(context -> debugging.attach(c, context)));
            programLoaders.attach(computer);
            computer.initialize(plugin -> programLoaders.initialized(plugin.getInstance()));
            debugging.finishInitialization();
            cpu.ifPresent(c -> {
                controller.attach(c, computer.getMemory().orElse(null), computer.getDevices());
                controller.reset().join();
            });
            return computer;
        } catch (PluginInitializationException | RuntimeException e) {
            computer.close();
            throw e;
        }
    }

    /**
     * Restores watches, breakpoints and annotations which the user made in the computer the last time. Automation must not
     * use it, because a breakpoint would stop the program.
     *
     * @param computer    initialized computer
     * @param annotations annotations of the computer
     * @param appSettings settings of the application, which can turn it off
     * @return saved state; close it before the computer
     */
    static DebuggerState openDebuggerState(VirtualComputer computer, AnnotationStore annotations, AppSettings appSettings) {
        return DebuggerState.open(
                ConfigFiles.getDebuggerStatePath(computer.getComputerConfig()), annotations,
                computer.getCPU().map(CPU::getAddressSpaceSize).orElse(0),
                appSettings.isDebuggerStateSaved()
        );
    }

    public static Optional<ComputerConfig> loadComputerConfigFromGui(
            GUI gui, AppSettings appSettings, Dialogs dialogs
    ) throws InterruptedException, InvocationTargetException {
        final AtomicReference<ComputerConfig> computerConfig = new AtomicReference<>();
        // The dialog has a Swing schema preview
        SwingUtilities.invokeAndWait(
                () -> new OpenComputerDialog(gui, appSettings, dialogs, computerConfig::set).show()
        );
        return Optional.ofNullable(computerConfig.get());
    }

    /**
     * Shows windows which the user wants to see right after the computer is opened.
     *
     * @param computer initialized computer
     */
    static void showWindowsAtStartup(VirtualComputer computer) {
        for (VirtualComputer.ComputerPlugin plugin : computer.getPlugins()) {
            if (!plugin.hasWindow() || !plugin.getWindowOptions().isShownAtStartup()) {
                continue;
            }
            try {
                if (plugin.getInstance() instanceof Memory) {
                    ((Memory) plugin.getInstance()).showGUI();
                } else {
                    ((Device) plugin.getInstance()).showGUI();
                }
            } catch (RuntimeException e) {
                LOGGER.error("Could not show the window of {}", plugin.getDescriptor().getTitle(), e);
            }
        }
    }

    public static LoadingDialog showSplashScreen(GUI gui) {
        LoadingDialog splash = new LoadingDialog(gui);
        splash.show();
        return splash;
    }

    public static void showMainWindow(VirtualComputer computer, EmulationController controller,
                                      AnnotationStore annotations, DebuggingImpl debugging,
                                      ProgramLoaders programLoaders, AppSettings appSettings,
                                      ExtendedDialogs dialogs, GUI gui, Optional<Path> inputFile,
                                      SwingDisplay display) throws InterruptedException, InvocationTargetException {
        SwingUtilities.invokeAndWait(() -> {
            StudioFrame mainWindow = new StudioFrame(
                    computer, controller, annotations, debugging,
                    openDebuggerState(computer, annotations, appSettings), programLoaders,
                    appSettings, dialogs, gui, inputFile
            );
            dialogs.setParent(mainWindow);
            display.setOwner(mainWindow);
            mainWindow.setVisible(true);
            showWindowsAtStartup(computer);
        });
    }
}
