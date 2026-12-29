/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
import net.emustudio.emulib.ui.GUI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import static net.emustudio.application.cmdline.Utils.*;
import static net.emustudio.application.gui.GuiUtils.setupLookAndFeel;
import static net.emustudio.application.gui.GuiUtils.windowIcon;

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

    @CommandLine.Option(names = "--format", paramLabel = "FORMAT",
            description = "output file format of the compiler, given by its extension, e.g. hex or bin")
    private String outputFormat;

    @CommandLine.Option(names = "--set", paramLabel = "TARGET.KEY=VALUE",
            description = "plugin setting for this run only (repeatable). TARGET is compiler, cpu, memory or "
                    + "device:<index, name or ID>; VALUE is a TOML literal")
    private List<String> settings = List.of();

    @Override
    public void run() {
        moveLogToStandardError();
        RunMode runMode = runner.noGui ? RunMode.CLI_AUTO : RunMode.GUI_AUTO;
        ExtendedDialogs dialogs = new NoGuiDialogsImpl();
        try {
            OptionalInt programLocation = parseProgramLocation();
            AppSettings appConfig = loadAppSettings(runMode);
            Display display = Display.NONE;
            if (runMode.isGui()) {
                setupLookAndFeel(appConfig);
                dialogs = new GuiDialogsImpl();
                SwingDisplay swingDisplay = new SwingDisplay();
                swingDisplay.setWindowIcon(windowIcon());
                display = swingDisplay;
            }
            GUI gui = new PluginWindows(display); // apart from windows of plugins

            Optional<ComputerConfig> computerConfigOpt = (runner.exclusive != null) ?
                    runner.exclusive.loadConfiguration() :
                    (runMode.isGui() ? loadComputerConfigFromGui(gui, appConfig, dialogs) : Optional.empty());

            if (computerConfigOpt.isEmpty()) {
                dialogs.showError("Virtual computer must be selected!", "Error");
                LOGGER.error("Virtual computer must be selected!");
                System.exit(1);
            }

            ComputerConfig computerConfig = SettingOverrides.apply(computerConfigOpt.get(), settings);

            Optional<LoadingDialog> splash = runMode.isGui() ? Optional.of(showSplashScreen(gui)) : Optional.empty();

            EmulationController controller = new EmulationController();
            AnnotationStore annotations = new AnnotationStore();
            ProgramLoaders programLoaders = new ProgramLoaders(controller);
            PluginWindows windows = new PluginWindows(display, true);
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
                splash.ifPresent(LoadingDialog::close);
            }
            boolean successful;
            try {
                Automation automation = new Automation(
                        computer, controller, programLoaders, runner.inputFile, runMode, gui, dialogs, waitForFinishMillis,
                        programLocation, outputFormat
                );
                automation.run();
                successful = automation.isSuccessful();
                // The user closes plugin windows after looking at the result
                windows.awaitClosed();
            } finally {
                controller.close();
                computer.close();
            }
            System.exit(successful ? 0 : 1);
        } catch (InvalidPluginException | PluginInitializationException | AutomationException e) {
            LOGGER.error(e.getMessage());
            LOGGER.debug("Automation failed", e);
            if (runMode.isGui()) {
                dialogs.showError(e.getMessage(), "Automation");
            }
            System.exit(1);
        } catch (Exception e) {
            LOGGER.error("Unexpected error during automation", e);
            dialogs.showError("Unexpected error during automation. Please see log file for details.", "Error");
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
