/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeFalse;

public class PackagedAutomationTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void terminalOverridesApplyForOneRun() throws Exception {
        Path dir = temp.getRoot().toPath();
        Path config = dir.resolve("brain.toml");
        Files.copy(installation().resolve("config/BrainDuck.toml"), config);
        byte[] original = Files.readAllBytes(config);
        byte[] input = {65, (byte) 0x80, (byte) 0xff};
        Files.writeString(dir.resolve("echo.b"), ",.,.,.");
        Files.write(dir.resolve("run.in"), input);
        run(0, "--computer-file", "brain.toml", "--input-file", "echo.b",
                "--set", "device:VT100-terminal.inputFileName=\"run.in\"",
                "--set", "device:0.outputFileName=\"run.out\"");
        assertArrayEquals(input, Files.readAllBytes(dir.resolve("run.out")));

        Files.write(dir.resolve("vt100-terminal.in"), new byte[]{1, 2, 3});
        run(0, "--computer-file", "brain.toml", "--input-file", "echo.b");
        assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(dir.resolve("vt100-terminal.out")));
        assertArrayEquals(original, Files.readAllBytes(config));
        assertTrue(run(1, "--computer-file", "brain.toml", "--set", "device:99.rows=40")
                .contains("Unknown --set target device:99"));
        assertTrue(run(1, "--computer-file", "brain.toml", "--set", "device:0.rows=[")
                .contains("Invalid --set value for device:0.rows"));
    }

    @Test
    public void ramTargetsSeparateTapeInstances() throws Exception {
        Path dir = temp.getRoot().toPath();
        Files.writeString(dir.resolve("echo.ram"), "READ 1\nWRITE 1\nHALT\n");
        Files.writeString(dir.resolve("tape.in"), "42\n");
        run(0, "--computer-name", "Random Access Machine (RAM)", "--input-file", "echo.ram",
                "--set", "device:1.inputFileName=\"tape.in\"", "--set", "device:2.outputFileName=\"ram.out\"");
        assertEquals(List.of("0 42"), Files.readAllLines(dir.resolve("ram.out")));
    }

    @Test
    public void altairKeepsDefaultTerminalInputAndAcceptsPaperTapePaths() throws Exception {
        Path dir = temp.getRoot().toPath();
        Files.writeString(dir.resolve("adm3A-terminal.in"), "A");
        Files.writeString(dir.resolve("reader.tape"), "T");
        Files.writeString(dir.resolve("i8080.asm"), "in 11h\nout 11h\nin 13h\nout 13h\nhlt\n");
        Files.writeString(dir.resolve("z80.asm"), "in a,(11h)\nout (11h),a\nin a,(13h)\nout (13h),a\nhalt\n");
        for (String computer : List.of("MITS Altair8800", "MITS Altair8800 (Z80)")) {
            run(0, "--computer-name", computer, "--input-file", computer.endsWith("(Z80)") ? "z80.asm" : "i8080.asm",
                    "--set", "device:88-ptr-ptp.readerFileName=\"reader.tape\"",
                    "--set", "device:88-ptr-ptp.punchFileName=\"punch.tape\"");
            assertEquals("A", Files.readString(dir.resolve("adm3A-terminal.out")));
            assertEquals("T", Files.readString(dir.resolve("punch.tape")));
        }
    }

    private static Path installation() {
        assumeFalse(System.getProperty("os.name").startsWith("Windows"));
        return Path.of(System.getProperty("emustudio.test.installation"));
    }

    private String run(int expected, String... options) throws Exception {
        Path log = temp.getRoot().toPath().resolve("console.log");
        List<String> command = new ArrayList<>(List.of(installation().resolve("emuStudio").toString(),
                "automation", "--no-gui"));
        command.addAll(List.of(options));
        ProcessBuilder builder = new ProcessBuilder(command).directory(temp.getRoot())
                .redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().keySet().removeAll(List.of("DISPLAY", "WAYLAND_DISPLAY",
                "EMUSTUDIO_CONFIG_DIR", "EMUSTUDIO_PLUGINS_DIR", "JAVA_TOOL_OPTIONS"));
        builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
        Process process = builder.start();
        try {
            assertTrue("Packaged launcher did not stop", process.waitFor(15, TimeUnit.SECONDS));
            String console = Files.readString(log);
            assertEquals(console, expected, process.exitValue());
            return console;
        } finally {
            if (process.isAlive()) process.destroyForcibly().waitFor();
        }
    }
}
