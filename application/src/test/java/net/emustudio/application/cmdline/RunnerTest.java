/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import net.emustudio.application.settings.ConfigFiles;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import picocli.CommandLine;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RunnerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testNoGuiGivenBeforeAndAfterAutomationStaysOn() {
        Runner runner = new Runner();
        new CommandLine(runner).parseArgs("--no-gui", "automation", "--no-gui");
        assertTrue(runner.noGui);
    }

    @Test
    public void testDirectoriesCanBeGivenBeforeAndAfterAutomation() {
        Runner runner = new Runner();
        Runner.createCommandLine(runner).parseArgs("--config-dir", "configs", "automation", "--plugins-dir", "plugins");
        assertEquals(Path.of("configs"), runner.configDirectory);
        assertEquals(Path.of("plugins"), runner.pluginsDirectory);
    }

    @Test
    public void testDirectoryOptionPrecedesEnvironmentAndInstallation() {
        assertEquals(Path.of("option"), Runner.resolveDirectory(Path.of("option"), "environment", null));
        assertEquals(Path.of("environment"), Runner.resolveDirectory(null, "environment", null));
        assertEquals(ConfigFiles.getDefaultBasePath(), Runner.resolveDirectory(null, " ", null));
        assertEquals(ConfigFiles.getDefaultBasePath(), Runner.resolveDirectory(null, null, null));
    }

    @Test
    public void testUserCopyOfConfigurationPrecedesOnlyInstallation() throws IOException {
        Path copy = folder.newFolder("emuStudio").toPath();
        String originalHome = System.getProperty("user.home");
        System.setProperty("user.home", folder.getRoot().toString());
        try {
            assertEquals(Path.of("environment"), Runner.resolveDirectory(null, "environment", "~/emuStudio"));
            assertEquals(copy, Runner.resolveDirectory(null, null, "~/emuStudio"));
            assertEquals(copy, Runner.resolveDirectory(null, null, copy.toString()));
            assertEquals(ConfigFiles.getDefaultBasePath(), Runner.resolveDirectory(null, null, "~/missing"));
        } finally {
            System.setProperty("user.home", originalHome);
        }
    }

    @Test
    public void testInvalidArgumentsAreRefused() {
        assertEquals(CommandLine.ExitCode.USAGE, Runner.createCommandLine().execute("-cl", "--bogus"));
        assertEquals(CommandLine.ExitCode.USAGE, Runner.createCommandLine().execute("-cl", "-ci", "abc"));
        assertEquals(CommandLine.ExitCode.USAGE, Runner.createCommandLine().execute("automation", "--waitmax", "abc"));
    }
}
