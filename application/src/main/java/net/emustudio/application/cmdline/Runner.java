/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import net.emustudio.application.Resources;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.gui.framework.DialogsGui;
import net.emustudio.application.gui.dialogs.LoadingDialog;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.Callable;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static net.emustudio.application.cmdline.Utils.*;
import static net.emustudio.application.settings.ConfigFiles.listConfigurationNames;
import static picocli.CommandLine.ScopeType.INHERIT;

@SuppressWarnings("unused")
@CommandLine.Command(
        name = "emuStudio",
        mixinStandardHelpOptions = true,
        versionProvider = Runner.VersionProvider.class,
        description = "Universal emulation platform and framework",
        subcommands = {AutomationCommand.class}
)
public class Runner implements Callable<Integer> {
    private static final Logger LOGGER = LoggerFactory.getLogger(Runner.class);

    @CommandLine.Option(names = {"-cn", "--computer-name"}, scope = INHERIT,
            description = "virtual computer name (see -cl for options)", paramLabel = "NAME")
    String configName;

    @CommandLine.Option(names = {"-cf", "--computer-file"}, scope = INHERIT,
            description = "virtual computer configuration file", paramLabel = "FILE")
    Path configFile;

    @CommandLine.Option(names = {"-ci", "--computer-index"}, scope = INHERIT,
            description = "virtual computer index (see -cl for options)", paramLabel = "INDEX")
    Integer configIndex;

    @CommandLine.Option(names = {"-i", "--input-file"}, scope = INHERIT,
            description = "input file name (source code)", paramLabel = "FILE")
    public Path inputFile;

    @CommandLine.Option(names = {"-cl", "--computers-list"}, scope = INHERIT,
            description = "list all existing virtual computers")
    private boolean listConfigs;

    @CommandLine.Option(names = "--config-dir", scope = INHERIT,
            description = "configuration base directory", paramLabel = "DIR")
    public Path configDirectory;

    @CommandLine.Option(names = "--plugins-dir", scope = INHERIT,
            description = "plugin base directory", paramLabel = "DIR")
    public Path pluginsDirectory;

    public static void main(String[] args) {
        int exitCode = executeArgs(args);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int executeArgs(String... args) {
        boolean windowsInstaller = DesktopWorkspace.isInstalled() && DesktopWorkspace.isWindows();
        return createCommandLine(new Runner()).execute(launchArguments(args, windowsInstaller));
    }

    static String[] launchArguments(String[] args, boolean windowsInstaller) {
        if (windowsInstaller && args.length == 1 && !args[0].startsWith("-")
                && args[0].toLowerCase(Locale.ROOT).endsWith(".toml")) {
            return new String[]{"--computer-file", args[0]};
        }
        return args;
    }

    static CommandLine createCommandLine(Runner runner) {
        CommandLine cmdline = new CommandLine(runner).setAllowSubcommandsAsOptionParameters(true);
        cmdline.registerConverter(Path.class, Path::of);
        cmdline.setExecutionStrategy(new CommandLine.RunLast() {
            @Override
            protected List<Object> handle(CommandLine.ParseResult result) {
                CommandLine.ParseResult subcommand = result.subcommand();
                CommandLine.ParseResult selected = subcommand == null ? result : subcommand;
                CommandLine command = selected.commandSpec().commandLine();
                runner.validateOptions(result, subcommand, command);
                if (runner.opensGui(selected)) {
                    try {
                        OptionalInt exitCode = SwayGuiLauncher.relaunchIfNeeded(result.originalArgs());
                        if (exitCode.isPresent()) {
                            int status = exitCode.getAsInt();
                            command.setExecutionResult(status);
                            return List.of(status);
                        }
                    } catch (IOException e) {
                        throw new CommandLine.ExecutionException(command, "Could not start emuStudio on Sway", e);
                    }
                }
                return super.handle(result);
            }
        });
        return cmdline;
    }

    private boolean opensGui(CommandLine.ParseResult selected) {
        Object command = selected.commandSpec().userObject();
        return command == this ? !listConfigs
                : command instanceof AutomationCommand && ((AutomationCommand) command).opensGui();
    }

    private void validateOptions(CommandLine.ParseResult result, CommandLine.ParseResult subcommand,
                                 CommandLine commandLine) {
        // Picocli validates repeats per command and does not support inherited argument groups.
        if (subcommand != null) {
            for (CommandLine.Model.OptionSpec option : subcommand.matchedOptions()) {
                if (option.inherited() && result.matchedOptions().contains(option.root())) {
                    throw new CommandLine.OverwrittenOptionException(commandLine, option,
                            "Option '" + option.longestName() + "' should be specified only once");
                }
            }
        }
        if (Stream.of(configName, configFile, configIndex).filter(Objects::nonNull).count() > 1) {
            throw new CommandLine.MutuallyExclusiveArgsException(commandLine,
                    "Specify only one of --computer-name, --computer-file, or --computer-index");
        }
    }

    @Override
    public Integer call() {
        if (listConfigs) {
            configureDirectories();
            try {
                AtomicInteger index = new AtomicInteger();
                System.out.println("Index\tComputer name");
                listConfigurationNames().forEach(name -> System.out.println(index.getAndIncrement() + "\t" + name));
            } catch (IOException e) {
                LOGGER.error("Could not list configuration names", e);
                return 1;
            }
            return 0;
        }

        try {
            // XRender mask uploads can stall Swing repaints on ARM Linux under XWayland.
            if ("Linux".equals(System.getProperty("os.name"))
                    && "aarch64".equals(System.getProperty("os.arch"))
                    && System.getenv("WAYLAND_DISPLAY") != null
                    && System.getProperty("sun.java2d.xrender") == null) {
                System.setProperty("sun.java2d.xrender", "false");
            }
            configureDesktopDirectories();
            AppSettings appConfig = AppSettings.load(true);
            EmuStudioGui gui = Utils.initializeGui(appConfig);
            DialogsGui dialogs = openDialogs(gui);
            Optional<ComputerConfig> computerConfigOpt = hasComputerSelection() ?
                    loadConfiguration() :
                    loadComputerConfigFromGui(appConfig, dialogs, gui);

            if (computerConfigOpt.isEmpty()) {
                System.err.println("Virtual computer must be selected!");
                return 1;
            }

            ComputerConfig computerConfig = computerConfigOpt.get();

            LoadingDialog splash = showSplashScreen(gui);
            ContextPoolImpl contextPool = new ContextPoolImpl(EMUSTUDIO_ID);
            VirtualComputer computer = loadComputer(
                    appConfig, computerConfig, dialogs, contextPool, gui
            );
            splash.dispose();

            showMainWindow(
                    computer, appConfig, dialogs, inputFile, gui
            );
            return 0;
        } catch (Exception e) {
            LOGGER.error("Unexpected error", e);
            return 1;
        }
    }

    private DialogsGui openDialogs(EmuStudioGui gui) {
        if (!DesktopWorkspace.isInstalled()) {
            return new DialogsGui(gui);
        }
        try {
            return new DialogsGui(gui, DesktopWorkspace.prepare());
        } catch (IOException e) {
            LOGGER.warn("Could not prepare the examples and media workspace", e);
            DialogsGui dialogs = new DialogsGui(gui);
            dialogs.showError("Could not prepare your examples and media workspace. " + e.getMessage(),
                    "Workspace unavailable");
            return dialogs;
        }
    }

    private void configureDesktopDirectories() throws IOException {
        String configOverride = System.getenv("EMUSTUDIO_CONFIG_DIR");
        if (DesktopWorkspace.isInstalled() && configDirectory == null
                && (configOverride == null || configOverride.isBlank())) {
            Path configBase = DesktopWorkspace.userConfigDirectory();
            DesktopWorkspace.seedConfiguration(DesktopWorkspace.installationDirectory(), configBase);
            configureDirectories(configBase);
        } else {
            configureDirectories();
        }
    }

    void configureDirectories() {
        configureDirectories(resolveDirectory(configDirectory, System.getenv("EMUSTUDIO_CONFIG_DIR"), () -> {
            Path installation = DesktopWorkspace.installationDirectory();
            return DesktopWorkspace.isInstalled()
                    ? DesktopWorkspace.existingConfigurationDirectory(installation, DesktopWorkspace.userConfigDirectory())
                    : installation;
        }));
    }

    private void configureDirectories(Path configBase) {
        ConfigFiles.setBasePaths(configBase, resolveDirectory(pluginsDirectory, System.getenv("EMUSTUDIO_PLUGINS_DIR")));
    }

    static Path resolveDirectory(Path commandLineValue, String environmentValue) {
        return resolveDirectory(commandLineValue, environmentValue, DesktopWorkspace::installationDirectory);
    }

    private static Path resolveDirectory(Path commandLineValue, String environmentValue, Supplier<Path> defaultDirectory) {
        if (commandLineValue != null) {
            return commandLineValue;
        }
        if (environmentValue != null && !environmentValue.isBlank()) {
            return Path.of(environmentValue);
        }
        return defaultDirectory.get();
    }

    boolean hasComputerSelection() {
        return configName != null || configFile != null || configIndex != null;
    }

    Optional<ComputerConfig> loadConfiguration() throws IOException {
        if (configName != null) {
            Optional<ComputerConfig> optConfig = ConfigFiles.loadConfiguration(configName);
            if (optConfig.isPresent()) {
                return optConfig;
            }
            throw new IOException("Non-existing virtual computer: " + configName);
        }
        if (configFile != null) {
            return ConfigFiles.loadConfiguration(configFile);
        }
        if (configIndex != null) {
            return ConfigFiles.loadConfiguration(configIndex);
        }
        return Optional.empty();
    }

    public static class VersionProvider implements CommandLine.IVersionProvider {

        @Override
        public String[] getVersion() {
            return new String[]{Resources.getVersion()};
        }
    }
}
