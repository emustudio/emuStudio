/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import net.emustudio.application.emulation.Automation;
import net.emustudio.application.gui.dialogs.AutoDialog;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.gui.framework.DialogsGui;
import net.emustudio.application.gui.framework.DialogsNoGui;
import net.emustudio.application.gui.dialogs.LoadingDialog;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.application.ui.Dialogs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

import javax.swing.JOptionPane;
import java.awt.*;
import java.util.Optional;
import java.util.concurrent.Callable;

import static net.emustudio.application.cmdline.Utils.*;

@SuppressWarnings("unused")
@CommandLine.Command(name = "automation", aliases = {"auto"}, mixinStandardHelpOptions = true,
        description = "run emulation automation")
public class AutomationCommand implements Callable<Integer> {
    private static final Logger LOGGER = LoggerFactory.getLogger("automation");

    @CommandLine.ParentCommand
    private Runner runner;

    @CommandLine.Option(names = {"-w", "--waitmax"}, paramLabel = "MILLIS", description = "wait at most MILLIS for the running CPU to stop")
    private int waitForFinishMillis = Automation.DONT_WAIT;

    @CommandLine.Option(names = "--gui", negatable = true, defaultValue = "true", fallbackValue = "true",
            description = "show/don't show GUI during automation")
    private boolean gui;

    @CommandLine.Option(names = {"-p", "--program-location"}, description = "program start location", paramLabel = "LOCATION")
    private String programLocation = "-1";


    @Override
    public Integer call() {
        if (!gui) {
            // AWT caches headless mode when first used, including during plugin construction.
            System.setProperty("java.awt.headless", "true");
        }
        runner.configureDirectories();
        Dialogs dialogs = new DialogsNoGui();
        DialogsGui guiDialogs = null;
        try {
            AppSettings appConfig = AppSettings.load(this.gui);
            EmuStudioGui gui = null;
            if (this.gui) {
                gui = new EmuStudioGui();
                gui.initialize(appConfig);
                guiDialogs = new DialogsGui(gui);
                dialogs = guiDialogs;
            }

            Optional<ComputerConfig> computerConfigOpt = runner.hasComputerSelection() ?
                    runner.loadConfiguration() :
                    (this.gui ? loadComputerConfigFromGui(appConfig, guiDialogs, gui) : Optional.empty());

            if (computerConfigOpt.isEmpty()) {
                dialogs.showError("Virtual computer must be selected!", "Error");
                LOGGER.error("Virtual computer must be selected!");
                return 1;
            }

            ComputerConfig computerConfig = computerConfigOpt.get();

            Optional<LoadingDialog> splash = this.gui ? Optional.of(showSplashScreen(gui)) : Optional.empty();

            ContextPoolImpl contextPool = new ContextPoolImpl(EMUSTUDIO_ID);
            try (VirtualComputer computer = loadComputer(
                    appConfig, computerConfig, dialogs, contextPool, gui
            )) {
                Integer programLocation = this.programLocation.equals("-1")
                        ? null : Numbers.parseRadix(this.programLocation);
                Automation automation = new Automation(
                        computer, runner.inputFile,
                        appConfig,
                        dialogs,
                        waitForFinishMillis,
                        programLocation
                );
                splash.ifPresent(Window::dispose);
                if (this.gui) {
                    AutoDialog progress = new AutoDialog(automation::cancel, gui);
                    automation.setProgressListener((action, enableStop) ->
                            EventQueue.invokeLater(() -> progress.setAction(action, enableStop)));
                    try {
                        progress.setVisible(true);
                        automation.run();
                    } finally {
                        progress.dispose();
                    }
                } else {
                    runHeadless(automation);
                }
                if (!automation.result().isSuccessful()) return 1;
            } finally {
                if (this.gui) {
                    // All automation dialogs use Swing's shared owner when opened without a parent.
                    EventQueue.invokeAndWait(() -> JOptionPane.getRootFrame().dispose());
                }
            }
            return 0;
        } catch (Exception e) {
            LOGGER.error("Unexpected error during automation", e);
            dialogs.showError("Unexpected error during automation. Please see log file for details.", "Error");
            return 1;
        }
    }

    private static void runHeadless(Automation automation) {
        Runtime runtime = Runtime.getRuntime();
        Thread shutdown = new Thread(() -> {
            automation.cancel();
            automation.result();
        }, "automation-shutdown");
        runtime.addShutdownHook(shutdown);
        try {
            automation.run();
        } finally {
            try {
                runtime.removeShutdownHook(shutdown);
            } catch (IllegalStateException shuttingDown) {
                // The hook is already waiting for the session to finish.
            }
        }
    }
}
