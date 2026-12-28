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

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.automation.Automation;
import net.emustudio.application.automation.AutomationException;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.ui.ExtendedDialogs;
import net.emustudio.application.ui.swing.GuiDialogsImpl;
import net.emustudio.application.ui.NoGuiDialogsImpl;
import net.emustudio.application.gui.dialogs.LoadingDialog;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.swing.SwingDisplay;
import net.emustudio.application.virtualcomputer.InvalidPluginException;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.number.Numbers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

import java.awt.*;
import java.util.Optional;
import java.util.OptionalInt;

import static net.emustudio.application.cmdline.Utils.*;
import static net.emustudio.application.gui.GuiUtils.setupLookAndFeel;

@SuppressWarnings("unused")
@CommandLine.Command(name = "automation", aliases = {"auto"}, description = "run emulation automation")
public class AutomationCommand implements Runnable {
    private static final Logger LOGGER = LoggerFactory.getLogger("automation");

    @CommandLine.ParentCommand
    private Runner runner;

    @CommandLine.Option(names = {"-w", "--waitmax"}, paramLabel = "MILLIS", description = "limit emulation time to max MILLIS (force kill afterwards)")
    private int waitForFinishMillis = Automation.DONT_WAIT;

    @CommandLine.Option(names = {"-p", "--program-location"}, description = "address where the CPU starts", paramLabel = "ADDRESS")
    private String programLocation;

    @Override
    public void run() {
        moveLogToStandardError();
        RunMode runMode = runner.noGui ? RunMode.CLI_AUTO : RunMode.GUI_AUTO;
        ExtendedDialogs dialogs = new NoGuiDialogsImpl();
        try {
            OptionalInt programLocation = parseProgramLocation();
            AppSettings appConfig = loadAppSettings(runMode);
            if (runMode.isGui()) {
                setupLookAndFeel(appConfig);
                dialogs = new GuiDialogsImpl();
            }

            Optional<ComputerConfig> computerConfigOpt = (runner.exclusive != null) ?
                    runner.exclusive.loadConfiguration() :
                    (runMode.isGui() ? loadComputerConfigFromGui(appConfig, dialogs) : Optional.empty());

            if (computerConfigOpt.isEmpty()) {
                dialogs.showError("Virtual computer must be selected!");
                LOGGER.error("Virtual computer must be selected!");
                System.exit(1);
            }

            ComputerConfig computerConfig = computerConfigOpt.get();

            Optional<LoadingDialog> splash = runMode.isGui() ? Optional.of(showSplashScreen()) : Optional.empty();

            EmulationController controller = new EmulationController();
            AnnotationStore annotations = new AnnotationStore();
            ProgramLoaders programLoaders = new ProgramLoaders(controller::setProgramStart);
            PluginWindows windows = new PluginWindows(runMode.isGui() ? new SwingDisplay() : Display.NONE);
            VirtualComputer computer;
            try {
                computer = loadComputer(
                        appConfig, computerConfig, dialogs, controller, annotations, new DebuggingImpl(annotations),
                        programLoaders, windows
                );
            } catch (Exception e) {
                controller.close();
                throw e;
            } finally {
                splash.ifPresent(Window::dispose);
            }
            try {
                Automation automation = new Automation(
                        computer, controller, programLoaders, runner.inputFile, runMode, dialogs, waitForFinishMillis,
                        programLocation
                );
                automation.run();
                // The user closes plugin windows after looking at the result
                windows.awaitClosed();
            } finally {
                controller.close();
                computer.close();
            }
            System.exit(0);
        } catch (InvalidPluginException | PluginInitializationException | AutomationException e) {
            LOGGER.error(e.getMessage());
            LOGGER.debug("Automation failed", e);
            if (runMode.isGui()) {
                dialogs.showError(e.getMessage(), "Automation");
            }
            System.exit(1);
        } catch (Exception e) {
            LOGGER.error("Unexpected error during automation", e);
            dialogs.showError("Unexpected error during automation. Please see log file for details.");
            System.exit(1);
        }
    }

    private OptionalInt parseProgramLocation() throws AutomationException {
        if (programLocation == null) {
            return OptionalInt.empty();
        }
        try {
            return OptionalInt.of(Numbers.parseInt(programLocation));
        } catch (NumberFormatException e) {
            throw new AutomationException("Invalid program location: " + programLocation);
        }
    }
}
