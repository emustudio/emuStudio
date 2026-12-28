/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
import net.emustudio.emulib.ui.GUI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static net.emustudio.application.cmdline.Utils.*;
import static net.emustudio.application.gui.GuiUtils.setupLookAndFeel;
import static net.emustudio.application.gui.GuiUtils.windowIcon;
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
    @CommandLine.Option(names = "--config-dir", scope = CommandLine.ScopeType.INHERIT, paramLabel = "DIR",
            description = "directory with emuStudio.toml and config/ (default: EMUSTUDIO_CONFIG_DIR, or the installation)")
    Path configDirectory;
    @CommandLine.Option(names = "--plugins-dir", scope = CommandLine.ScopeType.INHERIT, paramLabel = "DIR",
            description = "directory with compiler/, cpu/, memory/ and device/ (default: EMUSTUDIO_PLUGINS_DIR, or the "
                    + "installation)")
    Path pluginsDirectory;

    public static void main(String[] args) {
        int exitCode = createCommandLine().execute(args);
        if (exitCode != 0) {
            // with 0, the main window may be still open
            System.exit(exitCode);
        }
    }

    static CommandLine createCommandLine() {
        return createCommandLine(new Runner());
    }

    static CommandLine createCommandLine(Runner runner) {
        return new CommandLine(runner)
                .registerConverter(Path.class, Path::of)
                .setExecutionStrategy(parsed -> {
                    ConfigFiles.setBasePaths(
                            resolveDirectory(runner.configDirectory, System.getenv("EMUSTUDIO_CONFIG_DIR"),
                                    System.getProperty("emustudio.config")),
                            resolveDirectory(runner.pluginsDirectory, System.getenv("EMUSTUDIO_PLUGINS_DIR"), null)
                    );
                    return new CommandLine.RunLast().execute(parsed);
                });
    }

    /**
     * Installers copy the configuration for the user and pass its directory as {@code userCopy}. A leading
     * {@code ~/} stands for the home directory of the user. Without that copy, emuStudio uses the installation.
     */
    static Path resolveDirectory(Path option, String environment, String userCopy) {
        if (option != null) {
            return option;
        }
        if (environment != null && !environment.isBlank()) {
            return Path.of(environment);
        }
        if (userCopy != null) {
            Path directory = Path.of(userCopy.startsWith("~/")
                    ? System.getProperty("user.home") + userCopy.substring(1) : userCopy);
            if (Files.isDirectory(directory)) {
                return directory;
            }
        }
        return ConfigFiles.getDefaultBasePath();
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
            SwingDisplay display = new SwingDisplay();
            display.setWindowIcon(windowIcon());
            GUI gui = new PluginWindows(display); // apart from windows of plugins
            Optional<ComputerConfig> computerConfigOpt = (exclusive != null) ?
                    exclusive.loadConfiguration() :
                    loadComputerConfigFromGui(gui, appConfig, dialogs);

            if (computerConfigOpt.isEmpty()) {
                System.err.println("Virtual computer must be selected!");
                System.exit(1);
            }

            ComputerConfig computerConfig = computerConfigOpt.get();

            LoadingDialog splash = showSplashScreen(gui);
            EmulationController controller = new EmulationController();
            AnnotationStore annotations = new AnnotationStore();
            DebuggingImpl debugging = new DebuggingImpl(annotations);
            ProgramLoaders programLoaders = new ProgramLoaders(controller::setProgramStart);
            VirtualComputer computer;
            try {
                computer = loadComputer(
                        appConfig, computerConfig, dialogs, controller, annotations, debugging, programLoaders,
                        new PluginWindows(display)
                );
            } finally {
                splash.close();
            }

            showMainWindow(
                    computer, controller, annotations, debugging, programLoaders, appConfig, dialogs,
                    gui, Optional.ofNullable(inputFile), display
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
            if (configFile != null) {
                return ConfigFiles.loadConfiguration(configFile);
            }
            Optional<ComputerConfig> optConfig = (configName != null)
                    ? ConfigFiles.loadConfiguration(configName)
                    : ConfigFiles.loadConfiguration(configIndex);
            if (optConfig.isEmpty()) {
                System.err.println("Non-existing virtual computer: " + (configName != null ? configName : configIndex));
                System.exit(1);
            }
            return optConfig;
        }
    }

    public static class VersionProvider implements CommandLine.IVersionProvider {

        @Override
        public String[] getVersion() {
            return new String[]{Resources.getVersion()};
        }
    }
}
