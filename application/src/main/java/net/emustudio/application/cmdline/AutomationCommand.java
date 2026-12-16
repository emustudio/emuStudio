/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import com.electronwill.nightconfig.toml.TomlParser;
import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.compilation.CompilerSession;
import net.emustudio.application.emulation.Automation;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.dialogs.AutoDialog;
import net.emustudio.application.gui.dialogs.LoadingDialog;
import net.emustudio.application.gui.framework.DialogsGui;
import net.emustudio.application.gui.framework.DialogsNoGui;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.gui.framework.SwingEdt;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.compiler.Compiler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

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

    @CommandLine.Option(names = "--format", paramLabel = "FORMAT",
            description = "select compiler output for this run (hex, bin, tap, tzx, prl)")
    private String outputFormat;

    @CommandLine.Option(names = "--set", paramLabel = "TARGET.KEY=VALUE",
            description = "override a plugin setting for this run (repeatable, VALUE is a TOML literal)")
    private List<String> overrides = List.of();

    private static PluginConfig findPlugin(ComputerConfig config, String target) {
        Optional<PluginConfig> matched;
        switch (target) {
            case "compiler":
                matched = config.getCompiler();
                break;
            case "cpu":
                matched = config.getCPU();
                break;
            case "memory":
                matched = config.getMemory();
                break;
            default:
                matched = Optional.empty();
                if (target.startsWith("device:")) {
                    String selector = target.substring("device:".length());
                    List<PluginConfig> devices = config.getDevices();
                    if (selector.matches("[0-9]+")) {
                        int index = Integer.parseInt(selector);
                        if (index < devices.size()) return devices.get(index);
                    } else {
                        List<PluginConfig> matches = devices.stream()
                                .filter(device -> selector.equals(device.getPluginName()) || selector.equals(device.getPluginId()))
                                .collect(Collectors.toList());
                        if (matches.size() == 1) return matches.get(0);
                        if (matches.size() > 1) throw new IllegalArgumentException("Ambiguous --set target " + target);
                    }
                }
        }
        return matched.orElseThrow(() -> new IllegalArgumentException("Unknown --set target " + target));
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
                LOGGER.debug("Automation shutdown hook remains active during JVM shutdown");
            }
        }
    }

    boolean opensGui() {
        return gui;
    }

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
                gui = Utils.initializeGui(appConfig);
                guiDialogs = new DialogsGui(gui);
                dialogs = guiDialogs;
            }

            if (waitForFinishMillis < Automation.DONT_WAIT) {
                throw new IllegalArgumentException("--waitmax must be -1 or a nonnegative millisecond count");
            }
            if (outputFormat != null && runner.inputFile == null) {
                throw new IllegalArgumentException("--format requires --input-file");
            }
            if (runner.inputFile != null && (!Files.isRegularFile(runner.inputFile) || !Files.isReadable(runner.inputFile))) {
                throw new IOException("Cannot read --input-file " + runner.inputFile);
            }
            if (runner.configFile != null && (!Files.isRegularFile(runner.configFile) || !Files.isReadable(runner.configFile))) {
                throw new IOException("Cannot read --computer-file " + runner.configFile);
            }
            Optional<ComputerConfig> computerConfigOpt = runner.hasComputerSelection() ?
                    runner.loadConfiguration() :
                    (this.gui ? loadComputerConfigFromGui(appConfig, guiDialogs, gui) : Optional.empty());

            if (computerConfigOpt.isEmpty()) {
                dialogs.showError("Virtual computer must be selected!", "Error");
                LOGGER.error("Virtual computer must be selected!");
                return 1;
            }

            Optional<LoadingDialog> splash = this.gui ? Optional.of(showSplashScreen(gui)) : Optional.empty();

            ContextPoolImpl contextPool = new ContextPoolImpl(EMUSTUDIO_ID);
            ApplicationApiImpl api = new ApplicationApiImpl(contextPool, dialogs, gui);
            try (ComputerConfig computerConfig = configure(computerConfigOpt.get(), appConfig);
                 VirtualComputer computer = loadComputer(appConfig, computerConfig, api, contextPool);
                 EmulationController emulation = startEmulation(computer, contextPool, api);
                 CompilerSession compilation = CompilerSession.create(computer, contextPool)) {
                Integer programLocation = this.programLocation.equals("-1")
                        ? null : Numbers.parseRadix(this.programLocation);
                Automation automation = new Automation(
                        computer, emulation, compilation, runner.inputFile,
                        appConfig,
                        dialogs,
                        waitForFinishMillis,
                        programLocation,
                        outputPath(computer)
                );
                splash.ifPresent(Window::dispose);
                if (this.gui) {
                    EmuStudioGui framework = gui;
                    AutoDialog progress = SwingEdt.call(() -> new AutoDialog(automation::cancel, framework));
                    automation.setProgressListener((action, enableStop) ->
                            EventQueue.invokeLater(() -> progress.setAction(action, enableStop)));
                    try {
                        SwingEdt.run(() -> progress.setVisible(true));
                        automation.run();
                    } finally {
                        SwingEdt.run(progress::dispose);
                    }
                } else {
                    runHeadless(automation);
                }
                if (!automation.result().isSuccessful()) return 1;
            } finally {
                splash.ifPresent(Window::dispose);
                if (this.gui) {
                    // All automation dialogs use Swing's shared owner when opened without a parent.
                    SwingEdt.run(() -> JOptionPane.getRootFrame().dispose());
                }
            }
            return 0;
        } catch (Exception e) {
            LOGGER.error("Unexpected error during automation", e);
            dialogs.showError(e.getMessage(), "Automation failed");
            return 1;
        }
    }

    private Path outputPath(VirtualComputer computer) {
        if (outputFormat == null) {
            return null;
        }
        Compiler compiler = computer.getCompiler().orElseThrow();
        FileType type = compiler.getOutputFileTypes().stream()
                .filter(candidate -> candidate.getExtensions().stream().anyMatch(outputFormat::equalsIgnoreCase))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Compiler does not support output format " + outputFormat));
        return compiler.outputPath(runner.inputFile, type);
    }

    private ComputerConfig configure(ComputerConfig selected, AppSettings appSettings) throws IOException {
        if (runner.inputFile != null && selected.getCompiler().isEmpty()) {
            selected.close();
            throw new IllegalArgumentException("--input-file requires a compiler in the selected computer");
        }
        if (gui && overrides.isEmpty()) return selected;
        try (ComputerConfig original = selected) {
            ComputerConfig run = ComputerConfig.loadForAutomation(original.getPath());
            try {
                for (String override : overrides) {
                    int equals = override.indexOf('=');
                    int dot = override.lastIndexOf('.', equals - 1);
                    if (dot < 1 || equals <= dot + 1) {
                        throw new IllegalArgumentException("Expected --set TARGET.KEY=VALUE");
                    }
                    String target = override.substring(0, dot);
                    String key = override.substring(dot + 1, equals);
                    PluginConfig plugin = findPlugin(run, target);
                    if (plugin.getPluginType() == PLUGIN_TYPE.CPU && key.equals("frequency_khz")) {
                        throw new IllegalArgumentException("Set CPU frequency in the computer configuration file");
                    }
                    try {
                        var literal = new TomlParser().parse("value = " + override.substring(equals + 1));
                        if (literal.size() != 1 || !literal.contains("value")) throw new IllegalArgumentException();
                        new PluginSettingsImpl(plugin.getPluginSettings(), appSettings, () -> {
                        })
                                .set(key, literal.get("value"));
                        run.recordOverriddenSetting(plugin, key);
                    } catch (RuntimeException e) {
                        throw new IllegalArgumentException("Invalid --set value for " + target + "." + key, e);
                    }
                }
                return run;
            } catch (RuntimeException e) {
                run.close();
                throw e;
            }
        }
    }
}
