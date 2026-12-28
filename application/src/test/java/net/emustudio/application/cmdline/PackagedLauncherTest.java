/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Runs the native launcher of an application image. Tasks test[Platform]Package of Gradle set its path.
 */
public class PackagedLauncherTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testAutomationRunsProgramFromCallerDirectory() throws Exception {
        Files.writeString(folder.getRoot().toPath().resolve("echo input.b"), ",.");

        String output = run(0, "*", "-cn", "BrainDuck", "-i", "echo input.b", "automation", "--no-gui");

        assertTrue(output, output.contains("*"));
    }

    @Test
    public void testWrongCommandLineIsReportedByExitCode() throws Exception {
        run(2, "", "--invalid-option");
    }

    private String run(int expectedExitCode, String input, String... arguments) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(System.getProperty("emustudio.test.launcher")));
        command.addAll(List.of(arguments));
        Path inputFile = Files.writeString(folder.getRoot().toPath().resolve("input"), input);
        File output = folder.newFile();
        File errors = folder.newFile();

        Process process = new ProcessBuilder(command)
                .directory(folder.getRoot())
                .redirectInput(inputFile.toFile())
                .redirectOutput(output)
                .redirectError(errors)
                .start();
        try {
            assertTrue("The launcher did not finish", process.waitFor(2, TimeUnit.MINUTES));
        } finally {
            process.destroyForcibly();
        }
        assertEquals(Files.readString(errors.toPath()), expectedExitCode, process.exitValue());
        return Files.readString(output.toPath());
    }
}
