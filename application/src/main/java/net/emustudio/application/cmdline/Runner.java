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

import net.emustudio.application.Resources;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.ui.ExtendedDialogs;
import net.emustudio.application.ui.swing.GuiDialogsImpl;
import net.emustudio.application.gui.dialogs.LoadingDialog;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.swing.SwingDisplay;
import net.emustudio.application.virtualcomputer.InvalidPluginException;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.PluginInitializationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static net.emustudio.application.cmdline.Utils.*;
import static net.emustudio.application.gui.GuiUtils.setupLookAndFeel;
import static net.emustudio.application.settings.ConfigFiles.listConfigurationNames;

@SuppressWarnings("unused")
@CommandLine.Command(
        name = "emuStudio",
        mixinStandardHelpOptions = true,
        versionProvider = Runner.VersionProvider.class,
        description = "Universal emulation platform and framework",
        scope = CommandLine.ScopeType.INHERIT,
        subcommands = {AutomationCommand.class}
)
public class Runner implements Runnable {
    private static final Logger LOGGER = LoggerFactory.getLogger(Runner.class);
    // if a command is being run, default behavior is: do nothing
    private static boolean runsSomeCommand;
    @CommandLine.ArgGroup(heading = "Virtual computer%n")
    public Exclusive exclusive;
    @CommandLine.Option(names = {"-i", "--input-file"}, description = "input file name (source code)", paramLabel = "FILE")
    public Path inputFile;
    @CommandLine.Option(names = {"-cl", "--computers-list"}, description = "list all existing virtual computers")
    private boolean listConfigs;
    // Without an explicit default, picocli negates the current value when the inherited flag is given again
    // after the subcommand, so "--no-gui automation --no-gui" would turn the GUI back on.
    @CommandLine.Option(names = "--no-gui", defaultValue = "false", scope = CommandLine.ScopeType.INHERIT,
            description = "no windows: a text UI in the terminal, or console input/output with automation")
    public boolean noGui;

    public static void main(String[] args) {
        CommandLine cmdline = new CommandLine(new Runner());
        cmdline.registerConverter(Path.class, Path::of);
        cmdline.getCommandSpec().parser().collectErrors(true);

        CommandLine.ParseResult result = cmdline.parseArgs(args);
        runsSomeCommand = result.hasSubcommand();

        try {
            cmdline.execute(args);
        } catch (Exception e) {
            result.errors().forEach(System.err::println);
            System.exit(1);
        }
    }

    @Override
    public void run() {
        if (listConfigs) {
            try {
                AtomicInteger index = new AtomicInteger();
                System.out.println("Index\tComputer name");
                listConfigurationNames().forEach(name -> System.out.println(index.getAndIncrement() + "\t" + name));
            } catch (IOException e) {
                LOGGER.error("Could not list configuration names", e);
                System.exit(1);
            }
            System.exit(0);
        }

        if (runsSomeCommand) {
            return;
        }
        if (noGui) {
            Optional<ComputerConfig> computerConfig = Optional.empty();
            try {
                if (exclusive != null) {
                    computerConfig = exclusive.loadConfiguration();
                    if (computerConfig.isEmpty()) {
                        System.err.println("Virtual computer must be selected!");
                        System.exit(1);
                    }
                }
            } catch (IOException | RuntimeException e) {
                System.err.println("Could not load the virtual computer: " + e.getMessage());
                System.exit(1);
            }
            System.exit(TerminalMode.run(computerConfig, Optional.ofNullable(inputFile)));
        }
        ExtendedDialogs dialogs = new GuiDialogsImpl();
        try {
            AppSettings appConfig = loadAppSettings(RunMode.GUI);
            setupLookAndFeel(appConfig);
            Optional<ComputerConfig> computerConfigOpt = (exclusive != null) ?
                    exclusive.loadConfiguration() :
                    loadComputerConfigFromGui(appConfig, dialogs);

            if (computerConfigOpt.isEmpty()) {
                System.err.println("Virtual computer must be selected!");
                System.exit(1);
            }

            ComputerConfig computerConfig = computerConfigOpt.get();

            LoadingDialog splash = showSplashScreen();
            EmulationController controller = new EmulationController();
            AnnotationStore annotations = new AnnotationStore();
            DebuggingImpl debugging = new DebuggingImpl(annotations);
            ProgramLoaders programLoaders = new ProgramLoaders(controller::setProgramStart);
            SwingDisplay pluginDisplay = new SwingDisplay();
            VirtualComputer computer;
            try {
                computer = loadComputer(
                        appConfig, computerConfig, dialogs, controller, annotations, debugging, programLoaders,
                        new PluginWindows(pluginDisplay)
                );
            } finally {
                splash.dispose();
            }

            showMainWindow(
                    computer, controller, annotations, debugging, programLoaders, appConfig, dialogs,
                    Optional.ofNullable(inputFile), pluginDisplay
            );
        } catch (InvalidPluginException | PluginInitializationException e) {
            LOGGER.error("Could not open the computer", e);
            dialogs.showError(e.getMessage(), "Open computer");
            System.exit(1);
        } catch (Exception e) {
            LOGGER.error("Unexpected error", e);
            System.exit(1);
        }
    }

    public static class Exclusive {
        @CommandLine.Option(names = {"-cn", "--computer-name"},
                description = "virtual computer name (see -cl for options)",
                paramLabel = "NAME"
        )
        public String configName;

        @CommandLine.Option(
                names = {"-cf", "--computer-file"},
                description = "virtual computer configuration file",
                paramLabel = "FILE"
        )
        public Path configFile;

        @CommandLine.Option(
                names = {"-ci", "--computer-index"},
                description = "virtual computer index (see -cl for options)",
                paramLabel = "INDEX"
        )
        public Integer configIndex;

        public Optional<ComputerConfig> loadConfiguration() throws IOException {
            if (configName != null) {
                Optional<ComputerConfig> optConfig = ConfigFiles.loadConfiguration(configName);
                if (optConfig.isPresent()) {
                    return optConfig;
                }
                System.err.println("Non-existing virtual computer: " + configFile);
                System.exit(1);
            }
            if (configFile != null) {
                return ConfigFiles.loadConfiguration(configFile);
            }
            if (configIndex != null) {
                return ConfigFiles.loadConfiguration(configIndex);
            }
            return Optional.empty();
        }
    }

    public static class VersionProvider implements CommandLine.IVersionProvider {

        @Override
        public String[] getVersion() {
            return new String[]{Resources.getVersion()};
        }
    }
}
