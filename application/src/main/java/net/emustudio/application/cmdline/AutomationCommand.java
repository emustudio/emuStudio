/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.io.ParsingException;
import com.electronwill.nightconfig.toml.TomlParser;
import net.emustudio.application.emulation.Automation;
import net.emustudio.application.gui.dialogs.AutoDialog;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.gui.framework.DialogsGui;
import net.emustudio.application.gui.framework.DialogsNoGui;
import net.emustudio.application.gui.dialogs.LoadingDialog;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

import javax.swing.JOptionPane;
import java.awt.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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

    @CommandLine.Option(names = "--set", paramLabel = "TARGET.KEY=VALUE",
            description = "override a plugin setting for this run (repeatable, VALUE is a TOML literal)")
    private List<String> settings = new ArrayList<>();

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

            if (waitForFinishMillis < Automation.DONT_WAIT) {
                throw new IllegalArgumentException("--waitmax must be -1 or a nonnegative millisecond count");
            }
            if (runner.inputFile != null
                    && (!Files.isRegularFile(runner.inputFile) || !Files.isReadable(runner.inputFile))) {
                throw new IOException("Cannot read --input-file: " + runner.inputFile);
            }
            boolean transientSettings = !this.gui || !settings.isEmpty();
            Optional<ComputerConfig> computerConfigOpt = transientSettings && runner.configFile != null
                    ? Optional.of(ComputerConfig.loadForAutomation(runner.configFile))
                    : runner.hasComputerSelection() ? runner.loadConfiguration() :
                    (this.gui ? loadComputerConfigFromGui(appConfig, guiDialogs, gui) : Optional.empty());

            if (computerConfigOpt.isEmpty()) {
                dialogs.showError("Virtual computer must be selected!", "Error");
                LOGGER.error("Virtual computer must be selected!");
                return 1;
            }

            try (ComputerConfig computerConfig = transientSettings
                    ? automationConfig(computerConfigOpt.get()) : computerConfigOpt.get()) {
                return runComputer(computerConfig, appConfig, dialogs, gui);
            }
        } catch (Exception e) {
            LOGGER.error("Automation failed", e);
            String message = e.getMessage();
            dialogs.showError(message == null ? "Automation failed. See log for details." : message, "Automation");
            return 1;
        }
    }

    private ComputerConfig automationConfig(ComputerConfig selected) throws IOException {
        if (runner.configFile != null) return selected;
        try (ComputerConfig config = selected) {
            return ComputerConfig.loadForAutomation(config.getPath());
        }
    }

    private int runComputer(ComputerConfig config, AppSettings appConfig, Dialogs dialogs, EmuStudioGui gui)
            throws Exception {
        for (String setting : settings) applySetting(config, setting);
        if (runner.inputFile != null && config.getCompiler().isEmpty()) {
            throw new IllegalArgumentException("--input-file requires a compiler in the selected computer");
        }
        Integer start = programLocation.equals("-1") ? null : Numbers.parseRadix(programLocation);
        Optional<LoadingDialog> splash = this.gui ? Optional.of(showSplashScreen(gui)) : Optional.empty();
        ContextPoolImpl contextPool = new ContextPoolImpl(EMUSTUDIO_ID);
        try (VirtualComputer computer = loadComputer(appConfig, config, dialogs, contextPool, gui)) {
            Automation automation = new Automation(computer, runner.inputFile, appConfig, dialogs,
                    waitForFinishMillis, start);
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
            return automation.result().isSuccessful() ? 0 : 1;
        } finally {
            if (this.gui) {
                splash.ifPresent(Window::dispose);
                EventQueue.invokeAndWait(() -> JOptionPane.getRootFrame().dispose());
            }
        }
    }

    private static void applySetting(ComputerConfig config, String setting) {
        int equals = setting.indexOf('=');
        int dot = setting.indexOf('.');
        if (dot <= 0 || equals <= dot + 1) {
            throw new IllegalArgumentException("Expected --set TARGET.KEY=VALUE: " + setting);
        }
        String target = setting.substring(0, dot);
        String key = setting.substring(dot + 1, equals);
        if (!key.matches("[A-Za-z0-9_-]+") || key.startsWith(PluginSettings.EMUSTUDIO_PREFIX)) {
            throw new IllegalArgumentException("Invalid --set key: " + key);
        }
        PluginConfig plugin = findPlugin(config, target);
        Config parsed;
        try {
            parsed = new TomlParser().parse("value = " + setting.substring(equals + 1));
        } catch (ParsingException e) {
            throw new IllegalArgumentException("Invalid TOML value for --set " + target + "." + key, e);
        }
        if (parsed.size() != 1 || !parsed.contains("value")) {
            throw new IllegalArgumentException("Invalid TOML value for --set " + target + "." + key);
        }
        Object value = parsed.get("value");
        if (!(value instanceof String || value instanceof Boolean || value instanceof Integer || value instanceof Long
                || value instanceof Double || value instanceof List && ((List<?>) value).stream()
                .allMatch(String.class::isInstance))) {
            throw new IllegalArgumentException("Unsupported setting value for --set " + target + "." + key);
        }
        config.overrideSetting(plugin, key, value);
    }

    private static PluginConfig findPlugin(ComputerConfig config, String target) {
        if (target.startsWith("device:")) {
            String id = target.substring("device:".length());
            List<PluginConfig> devices = config.getDevices();
            if (id.matches("[0-9]+")) {
                int index = Integer.parseInt(id);
                if (index < devices.size()) return devices.get(index);
            } else {
                List<PluginConfig> matches = new ArrayList<>();
                for (PluginConfig device : devices) {
                    if (id.equals(device.getPluginId()) || id.equals(device.getPluginName())) matches.add(device);
                }
                if (matches.size() == 1) return matches.get(0);
                if (matches.size() > 1) {
                    throw new IllegalArgumentException("Ambiguous --set target " + target + ". Use device index or ID.");
                }
            }
        } else {
            Optional<PluginConfig> plugin;
            switch (target) {
                case "cpu": plugin = config.getCPU(); break;
                case "memory": plugin = config.getMemory(); break;
                case "compiler": plugin = config.getCompiler(); break;
                default: plugin = Optional.empty();
            }
            if (plugin.isPresent()) return plugin.get();
        }
        throw new IllegalArgumentException("Unknown --set target: " + target);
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
