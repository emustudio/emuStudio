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

import com.googlecode.lanterna.screen.Screen;
import com.googlecode.lanterna.screen.TerminalScreen;
import com.googlecode.lanterna.terminal.DefaultTerminalFactory;
import com.googlecode.lanterna.terminal.Terminal;
import com.googlecode.lanterna.terminal.ansi.UnixLikeTerminal;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.terminal.MainScreen;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.WindowWidget;
import net.emustudio.application.ui.terminal.TerminalDialogs;
import net.emustudio.application.ui.terminal.TerminalDisplay;
import net.emustudio.application.virtualcomputer.InvalidPluginException;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.PluginInitializationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.Console;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static net.emustudio.application.cmdline.Utils.loadAppSettings;
import static net.emustudio.application.cmdline.Utils.loadComputer;
import static net.emustudio.application.cmdline.Utils.moveLogToFile;

/**
 * Runs emuStudio in a text terminal ({@code --no-gui}). The log goes to a file, and the terminal is restored on exit.
 */
final class TerminalMode {
    private static final Logger LOGGER = LoggerFactory.getLogger(TerminalMode.class);
    private static final Path LOG_FILE = Path.of("logs", "emuStudio.log");

    private TerminalMode() {
    }

    /**
     * @param computerConfig chosen computer; if empty, the user chooses one
     * @param inputFile      source file to open
     * @return exit code
     */
    static int run(Optional<ComputerConfig> computerConfig, Optional<Path> inputFile) {
        if (!hasTerminal()) {
            System.err.println("emuStudio --no-gui needs a terminal, but the input or output is redirected.");
            System.err.println("Run it in a terminal, or use: emuStudio automation --no-gui");
            return 1;
        }
        AppSettings appSettings;
        try {
            appSettings = loadAppSettings(RunMode.CLI);
        } catch (IOException | RuntimeException e) {
            System.err.println("Could not load the settings: " + e.getMessage());
            return 1;
        }

        moveLogToFile(LOG_FILE);
        PrintStream out = System.out;
        PrintStream err = System.err;
        TerminalDisplay display;
        try {
            Terminal terminal = new DefaultTerminalFactory(out, System.in, StandardCharsets.UTF_8)
                    .setForceTextTerminal(true)
                    .setUnixTerminalCtrlCBehaviour(UnixLikeTerminal.CtrlCBehaviour.TRAP)
                    .createTerminal();
            Screen screen = new TerminalScreen(terminal);
            screen.startScreen();
            display = new TerminalDisplay(screen);
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Could not open the terminal", e);
            err.println("Could not open the terminal: " + e.getMessage());
            return 1;
        }

        // Plugins writing to the standard output would break the screen
        System.setOut(logStream("stdout"));
        System.setErr(logStream("stderr"));
        int exitCode;
        try {
            exitCode = run(display, appSettings, computerConfig, inputFile);
        } catch (Exception e) {
            LOGGER.error("Unexpected error", e);
            exitCode = 1;
        } finally {
            display.stop();
            System.setOut(out);
            System.setErr(err);
        }
        if (exitCode != 0) {
            err.println("emuStudio failed; see " + LOG_FILE.toAbsolutePath());
        }
        return exitCode;
    }

    private static int run(TerminalDisplay display, AppSettings appSettings, Optional<ComputerConfig> preselected,
                           Optional<Path> inputFile) throws IOException, InterruptedException {
        TerminalDialogs dialogs = new TerminalDialogs(display);
        Optional<ComputerConfig> computerConfig = preselected.isPresent() ? preselected : choose(dialogs);
        if (computerConfig.isEmpty()) {
            return 1;
        }

        EmulationController controller = new EmulationController();
        AnnotationStore annotations = new AnnotationStore();
        DebuggingImpl debugging = new DebuggingImpl(annotations);
        ProgramLoaders programLoaders = new ProgramLoaders(controller::setProgramStart);
        PluginWindows pluginWindows = new PluginWindows(display);
        VirtualComputer computer;
        try {
            computer = loadComputer(
                    appSettings, computerConfig.get(), dialogs, controller, annotations, debugging, programLoaders,
                    pluginWindows
            );
        } catch (InvalidPluginException | PluginInitializationException e) {
            LOGGER.error("Could not open the computer", e);
            dialogs.showError(e.getMessage(), "Open computer");
            controller.close();
            return 1;
        }

        PluginWindows appWindows = new PluginWindows(display);
        MainScreen mainScreen = new MainScreen(
                computer, controller, annotations, debugging, programLoaders, appSettings, dialogs, inputFile
        );
        try {
            WindowWidget window = (WindowWidget) appWindows.window("emuStudio - " + computerConfig.get().getName());
            mainScreen.build(window);
            display.showMain(window);
            appWindows.awaitClosed();
        } finally {
            mainScreen.dispose();
            appWindows.closeAll();
            controller.close();
            computer.close();
        }
        return 0;
    }

    private static Optional<ComputerConfig> choose(TerminalDialogs dialogs) throws IOException {
        List<String> names = ConfigFiles.listConfigurationNames();
        if (names.isEmpty()) {
            dialogs.showError("There is no virtual computer. Create one in the GUI first.", "Open computer");
            return Optional.empty();
        }
        Optional<String> name = dialogs.choose("Choose a virtual computer:", "Open computer", names, names.get(0));
        if (name.isEmpty()) {
            return Optional.empty();
        }
        return ConfigFiles.loadConfiguration(name.get());
    }

    private static boolean hasTerminal() {
        Console console = System.console();
        if (console == null) {
            return false;
        }
        try {
            // Since Java 22, the console exists also when the input or output is redirected
            return (Boolean) Console.class.getMethod("isTerminal").invoke(console);
        } catch (NoSuchMethodException e) {
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private static PrintStream logStream(String name) {
        Logger logger = LoggerFactory.getLogger(name);
        return new PrintStream(new OutputStream() {
            private final ByteArrayOutputStream line = new ByteArrayOutputStream();

            @Override
            public synchronized void write(int b) {
                if (b == '\n') {
                    flushLine();
                } else if (b != '\r') {
                    line.write(b);
                }
            }

            private void flushLine() {
                if (line.size() > 0) {
                    logger.info(line.toString(StandardCharsets.UTF_8));
                    line.reset();
                }
            }
        }, false, StandardCharsets.UTF_8);
    }
}
