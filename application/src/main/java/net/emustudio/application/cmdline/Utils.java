/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.compilation.CompilerSession;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.dialogs.LoadingDialog;
import net.emustudio.application.gui.dialogs.OpenComputerDialog;
import net.emustudio.application.gui.dialogs.StudioFrame;
import net.emustudio.application.gui.framework.DialogsGui;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.gui.framework.SwingEdt;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.InvalidPluginException;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.PluginInitializationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

public class Utils {
    public static final long EMUSTUDIO_ID = 0L;
    private static final Logger LOGGER = LoggerFactory.getLogger(Utils.class);

    static EmuStudioGui initializeGui(AppSettings settings) {
        return SwingEdt.call(() -> {
            EmuStudioGui gui = new EmuStudioGui();
            gui.initialize(settings);
            return gui;
        });
    }

    /**
     * Constructs and initializes the plugins; closes them when initialization fails.
     */
    public static VirtualComputer loadComputer(
            AppSettings appConfig,
            ComputerConfig computerConfig,
            ApplicationApiImpl api,
            ContextPoolImpl contextPool
    ) throws InvalidPluginException, IOException, PluginInitializationException {
        VirtualComputer computer = VirtualComputer.create(computerConfig, appConfig, api);
        try {
            computer.initialize(contextPool);
            return computer;
        } catch (PluginInitializationException | RuntimeException | Error failure) {
            closeAfterFailure(computer, failure);
            throw failure;
        }
    }

    /**
     * Creates the machine of an initialized computer and resets it; closes the machine when the reset fails.
     */
    public static EmulationController startEmulation(
            VirtualComputer computer, ContextPoolImpl contextPool, ApplicationApiImpl api
    ) throws ContextNotFoundException {
        EmulationController emulation = EmulationController.create(computer, contextPool, api);
        try {
            emulation.reset().join();
            return emulation;
        } catch (RuntimeException | Error failure) {
            closeAfterFailure(emulation, failure);
            throw failure;
        }
    }

    static void closeAfterFailure(AutoCloseable resource, Throwable failure) {
        try {
            resource.close();
        } catch (Throwable closeError) {
            if (closeError != failure) failure.addSuppressed(closeError);
        }
    }

    public static Optional<ComputerConfig> loadComputerConfigFromGui(
            AppSettings appSettings, DialogsGui dialogs, EmuStudioGui gui
    ) {
        List<ComputerConfig> configurations = loadConfigurationsForChooser(dialogs);
        return SwingEdt.call(() -> {
            AtomicReference<ComputerConfig> computerConfig = new AtomicReference<>();
            OpenComputerDialog dialog = new OpenComputerDialog(appSettings, dialogs, computerConfig::set, gui, configurations);
            dialogs.setParent(dialog);
            try {
                dialog.setVisible(true);
            } finally {
                dialogs.setParent(null);
            }
            return Optional.ofNullable(computerConfig.get());
        });
    }

    private static List<ComputerConfig> loadConfigurationsForChooser(Dialogs dialogs) {
        try {
            return ConfigFiles.loadConfigurations();
        } catch (IOException e) {
            LOGGER.error("Could not load computer configurations", e);
            dialogs.showError("Could not load computer configurations. Please consult log file for details.", "Error");
            return List.of();
        }
    }

    public static LoadingDialog showSplashScreen(GUI gui) {
        return SwingEdt.call(() -> {
            LoadingDialog splash = new LoadingDialog(gui);
            splash.setVisible(true);
            return splash;
        });
    }

    public static void showMainWindow(VirtualComputer computer, EmulationController emulation,
                                      CompilerSession compilation, AppSettings appSettings, DialogsGui dialogs,
                                      Path inputFile, EmuStudioGui gui)
            throws InterruptedException, InvocationTargetException {
        Runnable showWindow = () -> {
            StudioFrame mainWindow = new StudioFrame(
                    computer, emulation, compilation, appSettings, dialogs,
                    emulation.getInspectionMemory().orElse(null), inputFile, gui
            );

            dialogs.setParent(mainWindow);
            mainWindow.setVisible(true);
        };
        if (SwingUtilities.isEventDispatchThread()) {
            showWindow.run();
        } else {
            SwingUtilities.invokeAndWait(showWindow);
        }
    }
}
