/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import net.emustudio.application.Resources;
import net.emustudio.application.settings.ComputerConfig;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import picocli.CommandLine;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.Assert.*;

public class RunnerTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void versionProviderReturnsApplicationVersion() throws Exception {
        assertArrayEquals(new String[]{Resources.getVersion()}, new Runner.VersionProvider().getVersion());
    }

    @Test
    public void loadsConfigurationFromExplicitFileAndReturnsEmptyWithoutOptions() throws Exception {
        File configFile = temporaryFolder.newFile("computer.toml");
        configFile.delete();
        try (ComputerConfig ignored = ComputerConfig.create("Test computer", configFile.toPath())) {
            Runner runner = new Runner();
            runner.configFile = configFile.toPath();

            Optional<ComputerConfig> loaded = runner.loadConfiguration();
            assertTrue(loaded.isPresent());
            assertEquals("Test computer", loaded.orElseThrow(AssertionError::new).getName());
            loaded.orElseThrow(AssertionError::new).close();
        }

        assertFalse(new Runner().loadConfiguration().isPresent());
    }

    @Test
    public void rootAndAutomationHelpShowTheInheritedOptions() {
        StringWriter output = new StringWriter();
        CommandLine cmdline = Runner.createCommandLine(new Runner()).setOut(new PrintWriter(output));

        assertEquals(0, cmdline.execute("--help"));
        assertTrue(output.toString().contains("Usage: emuStudio "));
        assertTrue(output.toString().contains("automation, auto"));
        assertTrue(output.toString().contains("--computer-name"));
        assertFalse(output.toString().contains("--waitmax"));

        for (String command : new String[]{"automation", "auto"}) {
            output.getBuffer().setLength(0);
            assertEquals(0, cmdline.execute(command, "--help"));
            assertTrue(output.toString().contains("Usage: emuStudio automation "));
            assertTrue(output.toString().contains("--computer-name"));
            assertTrue(output.toString().contains("--waitmax"));
        }
    }

    @Test
    public void commandLineParsesInheritedOptionsBeforeAndAfterSubcommand() {
        CommandLine cmdline = Runner.createCommandLine(new Runner());

        CommandLine.ParseResult before = cmdline.parseArgs("-cn", "auto", "automation", "--no-gui");
        assertTrue(before.hasSubcommand());
        assertEquals("auto", ((Runner) before.commandSpec().userObject()).configName);

        CommandLine.ParseResult after = cmdline.parseArgs(
                "-i", "automation", "auto", "--no-gui", "-cn", "auto", "--config-dir", "/config", "--plugins-dir=/plugins");
        assertTrue(after.hasSubcommand());
        Runner runner = (Runner) after.commandSpec().userObject();
        assertEquals(Path.of("automation"), runner.inputFile);
        assertEquals("auto", runner.configName);
        assertEquals(Path.of("/config"), runner.configDirectory);
        assertEquals(Path.of("/plugins"), runner.pluginsDirectory);
    }

    @Test
    public void commandNamesCanBeOptionValuesWithoutSelectingASubcommand() {
        Runner runner = new Runner();
        CommandLine.ParseResult result = Runner.createCommandLine(runner).parseArgs(
                "--computer-name", "auto", "--computers-list", "--input-file", "automation");

        assertFalse(result.hasSubcommand());
        assertTrue(result.hasMatchedOption("--computers-list"));
        assertEquals("auto", runner.configName);
        assertEquals(Path.of("automation"), runner.inputFile);
    }

    @Test
    public void rejectsConflictingComputerSelectorsAcrossCommands() {
        StringWriter errors = new StringWriter();
        CommandLine cmdline = Runner.createCommandLine(new Runner()).setErr(new PrintWriter(errors));

        assertEquals(2, cmdline.execute("-cn", "BrainDuck", "automation", "-ci", "1", "--no-gui"));
        assertTrue(errors.toString().contains("Specify only one of --computer-name, --computer-file, or --computer-index"));
    }

    @Test
    public void rejectsRepeatedInheritedOptionsAcrossCommands() {
        StringWriter errors = new StringWriter();
        CommandLine cmdline = Runner.createCommandLine(new Runner()).setErr(new PrintWriter(errors));

        assertEquals(2, cmdline.execute("-cn", "BrainDuck", "auto", "--computer-name", "auto", "--no-gui"));
        assertTrue(errors.toString().contains("Option '--computer-name' should be specified only once"));
    }

    @Test
    public void directoryResolutionUsesCliThenEnvironmentThenUserCopyThenWorkingDirectory() throws IOException {
        Path home = temporaryFolder.newFolder("home").toPath();
        Files.createDirectories(home.resolve("emuStudio"));
        String originalHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        try {
            assertEquals(Path.of("cli"), Runner.resolveDirectory(Path.of("cli"), "environment", "~/emuStudio"));
            assertEquals(Path.of("environment"), Runner.resolveDirectory(null, "environment", "~/emuStudio"));
            assertEquals(home.resolve("emuStudio"), Runner.resolveDirectory(null, "", "~/emuStudio"));
            assertEquals(Path.of(System.getProperty("user.dir")), Runner.resolveDirectory(null, "", "~/missing"));
            assertEquals(Path.of(System.getProperty("user.dir")), Runner.resolveDirectory(null, "", null));
        } finally {
            System.setProperty("user.home", originalHome);
        }
    }
}
