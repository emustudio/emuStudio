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
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.cmdline;

import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.ExtendedDialogs;
import net.emustudio.application.gui.dialogs.LoadingDialog;
import net.emustudio.application.gui.dialogs.OpenComputerDialog;
import net.emustudio.application.gui.dialogs.StudioFrame;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.virtualcomputer.InvalidPluginException;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.PluginInitializationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

public class Utils {
    private static final Logger LOGGER = LoggerFactory.getLogger(Runner.class);

    public static AppSettings loadAppSettings(RunMode runMode) throws IOException {
        Path configFile = Path.of("emuStudio.toml");
        if (Files.notExists(configFile)) {
            LOGGER.warn("No configuration file found; creating empty one");
            Files.createFile(configFile);
        }

        return AppSettings.fromFile(configFile, runMode);
    }

    /**
     * Loads and initializes a computer. The controller then controls its CPU, and the computer is reset.
     *
     * @return initialized computer
     */
    public static VirtualComputer loadComputer(
            AppSettings appSettings,
            ComputerConfig computerConfig,
            ExtendedDialogs dialogs,
            EmulationController controller
    ) throws InvalidPluginException, PluginInitializationException {
        RunMode runMode = appSettings.getRunMode();
        VirtualComputer computer = VirtualComputer.create(
                computerConfig,
                (pluginId, descriptor, contextPool) -> new ApplicationApiImpl(
                        pluginId, runMode, contextPool, controller, dialogs
                ),
                !runMode.isAutomation()
        );
        try {
            computer.initialize();
            computer.getCPU().ifPresent(cpu -> {
                controller.attach(cpu, computer.getMemory().orElse(null), computer.getDevices());
                controller.reset().join();
            });
            return computer;
        } catch (PluginInitializationException | RuntimeException e) {
            computer.close();
            throw e;
        }
    }

    public static Optional<ComputerConfig> loadComputerConfigFromGui(
            AppSettings appSettings, ExtendedDialogs dialogs
    ) {
        final AtomicReference<ComputerConfig> computerConfig = new AtomicReference<>();
        OpenComputerDialog dialog = new OpenComputerDialog(appSettings, dialogs, computerConfig::set);
        dialogs.setParent(dialog);
        dialog.setVisible(true);
        dialogs.setParent(null);
        return Optional.ofNullable(computerConfig.get());
    }

    public static LoadingDialog showSplashScreen() {
        LoadingDialog splash = new LoadingDialog();
        splash.setVisible(true);
        return splash;
    }

    public static void showMainWindow(VirtualComputer computer, EmulationController controller, AppSettings appSettings,
                                      ExtendedDialogs dialogs, Optional<Path> inputFile) {
        StudioFrame mainWindow = new StudioFrame(computer, controller, appSettings, dialogs, inputFile);
        dialogs.setParent(mainWindow);
        mainWindow.setVisible(true);
    }
}
