/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import net.emustudio.application.Resources;
import net.emustudio.application.emulation.Automation;
import net.emustudio.application.settings.ComputerConfig;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import picocli.CommandLine;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.Assert.*;

public class RunnerTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final CommandLine cmdline = Runner.createCommandLine(new Runner());
    private final StringWriter output = new StringWriter();

    @Test
    public void automationDefaultsToGuiWithoutWaitingOrAProgramLocation() throws Exception {
        AutomationCommand command = automation("automation");

        assertTrue(command.opensGui());
        assertEquals(Automation.DONT_WAIT, field(command, "waitForFinishMillis"));
        assertEquals("-1", field(command, "programLocation"));
    }

    @Test
    public void automationOptionsAcceptShortAndLongNamesUnderBothCommandNames() throws Exception {
        AutomationCommand shortNames = automation("auto", "-w", "0", "--no-gui", "-p", "0x100");
        AutomationCommand longNames = automation("automation", "--waitmax", "3000", "--gui", "--program-location", "256");

        assertFalse(shortNames.opensGui());
        assertEquals(0, field(shortNames, "waitForFinishMillis"));
        assertEquals("0x100", field(shortNames, "programLocation"));
        assertTrue(longNames.opensGui());
        assertEquals(3000, field(longNames, "waitForFinishMillis"));
        assertEquals("256", field(longNames, "programLocation"));
    }

    @Test
    public void removedDebuggerOptionsAreRejected() {
        assertThrows(CommandLine.UnmatchedArgumentException.class,
                () -> parse("auto", "--record-instructions", "run.emutrace"));
        assertThrows(CommandLine.UnmatchedArgumentException.class,
                () -> parse("auto", "--debug-script", "check.debug"));
    }

    @Test
    public void inheritedOptionsParseBeforeAndAfterTheSubcommand() {
        CommandLine.ParseResult before = parse("-cn", "auto", "-i", "test.asm", "automation", "--no-gui");
        Runner after = runner(parse(
                "-i", "automation", "auto", "--no-gui", "-cn", "auto", "--config-dir", "/config", "--plugins-dir=/plugins"));

        assertTrue(before.hasSubcommand());
        assertEquals("auto", runner(before).configName);
        assertEquals(Path.of("test.asm"), runner(before).inputFile);
        assertEquals(Path.of("automation"), after.inputFile);
        assertEquals("auto", after.configName);
        assertEquals(Path.of("/config"), after.configDirectory);
        assertEquals(Path.of("/plugins"), after.pluginsDirectory);
    }

    @Test
    public void commandNamesCanBeOptionValuesWithoutSelectingASubcommand() {
        CommandLine.ParseResult result = parse(
                "--computer-name", "auto", "--computers-list", "--input-file", "automation");

        assertFalse(result.hasSubcommand());
        assertTrue(result.hasMatchedOption("--computers-list"));
        assertEquals("auto", runner(result).configName);
        assertEquals(Path.of("automation"), runner(result).inputFile);
    }

    @Test
    public void helpAndVersionDescribeTheRootAndAutomationCommands() {
        cmdline.setOut(new PrintWriter(output));

        String version = execute(0, "--version");
        String rootHelp = execute(0, "--help");
        String automationHelp = execute(0, "automation", "--help");
        String aliasHelp = execute(0, "auto", "--help");

        assertTrue(version.contains(Resources.getVersion()));
        assertTrue(rootHelp.contains("Usage: emuStudio "));
        assertTrue(rootHelp.contains("automation, auto"));
        assertTrue(rootHelp.contains("--computer-name"));
        assertFalse(rootHelp.contains("--waitmax"));
        for (String help : new String[]{automationHelp, aliasHelp}) {
            assertTrue(help.contains("Usage: emuStudio automation "));
            assertTrue(help.contains("--computer-name"));
            assertTrue(help.contains("--waitmax"));
        }
    }

    @Test
    public void conflictingOrRepeatedComputerSelectorsAcrossCommandsAreUsageErrors() {
        cmdline.setErr(new PrintWriter(output));

        String conflicting = execute(2, "-cn", "BrainDuck", "automation", "-ci", "1", "--no-gui");
        String repeated = execute(2, "-cn", "BrainDuck", "auto", "--computer-name", "auto", "--no-gui");

        assertTrue(conflicting.contains("Specify only one of --computer-name, --computer-file, or --computer-index"));
        assertTrue(repeated.contains("Option '--computer-name' should be specified only once"));
    }

    @Test
    public void explicitComputerFileIsLoadedAndNoSelectionLoadsNothing() throws Exception {
        Path configFile = temporaryFolder.getRoot().toPath().resolve("computer.toml");
        ComputerConfig.create("Test computer", configFile).close();
        Runner runner = new Runner();
        runner.configFile = configFile;

        Optional<ComputerConfig> loaded = runner.loadConfiguration();
        Optional<ComputerConfig> nothing = new Runner().loadConfiguration();

        try (ComputerConfig config = loaded.orElseThrow()) {
            assertEquals("Test computer", config.getName());
        }
        assertTrue(nothing.isEmpty());
    }

    @Test
    public void directoryResolutionUsesCliThenEnvironmentThenWorkingDirectory() {
        assertEquals(Path.of("cli"), Runner.resolveDirectory(Path.of("cli"), "environment"));
        assertEquals(Path.of("environment"), Runner.resolveDirectory(null, "environment"));
        assertEquals(Path.of(System.getProperty("user.dir")), Runner.resolveDirectory(null, ""));
    }

    private static CommandLine.ParseResult parse(String... args) {
        return Runner.createCommandLine(new Runner()).parseArgs(args);
    }

    private static AutomationCommand automation(String... args) {
        return (AutomationCommand) parse(args).subcommand().commandSpec().userObject();
    }

    private static Runner runner(CommandLine.ParseResult result) {
        return (Runner) result.commandSpec().userObject();
    }

    private String execute(int expectedExitCode, String... args) {
        output.getBuffer().setLength(0);
        assertEquals(expectedExitCode, cmdline.execute(args));
        return output.toString();
    }

    private static Object field(AutomationCommand command, String name) throws ReflectiveOperationException {
        Field field = AutomationCommand.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(command);
    }
}
