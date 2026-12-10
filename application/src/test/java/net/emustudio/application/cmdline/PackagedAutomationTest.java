/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.file.FileConfig;
import com.electronwill.nightconfig.core.file.FileNotFoundAction;
import com.electronwill.nightconfig.toml.TomlParser;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.virtualcomputer.PluginLoader;
import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runners.model.MultipleFailureException;

import javax.imageio.ImageIO;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import java.util.jar.Attributes;
import java.util.stream.Collectors;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeFalse;

public class PackagedAutomationTest {
    private static final String RAM = "Random Access Machine (RAM)";
    private static final String RASP = "Random-Access Stored Program (RASP)";
    private static final String SSEM = "SSEM (Baby)";
    private static final String SPACE_INVADERS = "Space Invaders";
    private static final String SPECTRUM = "ZX Spectrum 48K + AY";
    private static final String SPECTRUM_128 = "Sinclair ZX Spectrum 128K";
    private static final String ALTAIR = "MITS Altair8800";
    private static final String ALTAIR_Z80 = "MITS Altair8800 (Z80)";
    private static final String BRAIN_DUCK = "BrainDuck";
    private static final String IBM_XT = "IBM PC/XT (5160)";

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();
    private Path installation;
    private String nativeLauncher;
    private Path runDir;
    private Path log;

    @Before
    public void setUp() throws Exception {
        nativeLauncher = System.getProperty("emustudio.test.launcher");
        assumeFalse("Windows packaged tests require the native launcher",
                nativeLauncher == null && System.getProperty("os.name").startsWith("Windows"));
        installation = Path.of(System.getProperty("emustudio.test.installation"));
        runDir = temp.newFolder().toPath();
        log = runDir.resolve("console.log");
    }

    @Test
    public void launchesFromCallerDirectory() throws Exception {
        writeSource("echo input.b", ",.");
        Files.write(runDir.resolve("vt100-terminal.in"), new byte[]{42});

        normal("--computer-name", BRAIN_DUCK, "--input-file", "echo input.b");
        assertArrayEquals(new byte[]{42}, read("vt100-terminal.out"));
        assertEquals(2, run("--invalid-option"));
    }

    @Test
    public void programLocationOverridesTheCpuStartForOnlyOneRun() throws Exception {
        writeSource("two-entry-points.asm", "org 0100h\nmvi a,31h\nout 11h\nhlt\n"
                + "org 0200h\nmvi a,32h\nout 11h\nhlt\n");

        normal("--computer-name", ALTAIR, "--input-file", "two-entry-points.asm", "--program-location", "0x200",
                "--set", file("device:adm3A-terminal.outputFileName", "override.out"));
        normal("--computer-name", ALTAIR, "--input-file", "two-entry-points.asm",
                "--set", file("device:adm3A-terminal.outputFileName", "default.out"));

        assertArrayEquals(new byte[] {0x32}, read("override.out"));
        assertArrayEquals(new byte[] {0x31}, read("default.out"));
    }

    @Test
    public void assemblerFormatAppliesToOneRun() throws Exception {
        writeSource("override.asm", "hlt\n");
        writeSource("default.asm", "hlt\n");
        Path config = runDir.resolve("format.toml");
        String configuration = Files.readString(installation.resolve("config/MITSAltair8800.toml"));
        Files.writeString(config, configuration);

        normal("--computer-file", "format.toml", "--input-file", "override.asm", "--format", "bin");
        normal("--computer-file", "format.toml", "--input-file", "default.asm");

        assertArrayEquals(new byte[]{0x76}, read("override.bin"));
        assertFalse(Files.exists(runDir.resolve("override.hex")));
        assertEquals(List.of(":010000007689", ":00000001FF"), Files.readAllLines(runDir.resolve("default.hex")));
        assertEquals(configuration, Files.readString(config));
    }

    @Test
    public void automationUsesThePreferredRsxExtensionForPrl() throws Exception {
        writeSource("module.asm", "org 0100h\nhlt\n");

        normal("--computer-name", ALTAIR, "--input-file", "module.asm", "--format", "prl");

        byte[] rsx = read("module.rsx");
        assertEquals(1, rsx[1]);
        assertArrayEquals(new byte[]{0x76, 0}, Arrays.copyOfRange(rsx, 256, rsx.length));
        assertFalse(Files.exists(runDir.resolve("module.prl")));
    }

    @Test
    public void automationPassesCustomTzxTimingToThePackagedAssembler() throws Exception {
        writeSource("turbo.asm", "org 08000h\nhalt\n");

        normal("--computer-name", ALTAIR_Z80, "--input-file", "turbo.asm", "--format", "tzx",
                "--set", "compiler.tzxTurbo=true", "--set", "compiler.tzxPilotPulse=800",
                "--set", "compiler.tzxTonePulses=10", "--set", "compiler.tzxPauseMs=250");

        byte[] tape = read("turbo.tzx");
        assertArrayEquals(new byte[]{0x10, (byte) 250, 0, 19, 0, 0, 3}, Arrays.copyOfRange(tape, 10, 17));
        assertArrayEquals(new byte[]{0x12, 0x78, 0x08, 10, 0, 0x11, 0x20, 0x03}, Arrays.copyOfRange(tape, 34, 42));
        assertArrayEquals(new byte[]{(byte) 0xff, 0x76, (byte) 0x89}, Arrays.copyOfRange(tape, tape.length - 3, tape.length));
    }

    @Test
    public void automationRejectsUnknownFormatsAndUnsupportedCompilers() throws Exception {
        writeSource("program.b", "+.");

        fails("Compiler does not support output format wav", "--computer-name", BRAIN_DUCK,
                "--input-file", "program.b", "--format", "wav");
        fails("Compiler does not support output format bin", "--computer-name", BRAIN_DUCK,
                "--input-file", "program.b", "--format", "bin");
        assertFalse(Files.exists(runDir.resolve("program.bin")));
    }

    @Test
    public void shipsExamplesAndMediaByVirtualComputer() {
        List<String> installedFiles = List.of(
                "examples/altair8800/8080/reverse.asm",
                "examples/altair8800/8080/include/getchar.inc",
                "examples/altair8800/z80/reverse.asm",
                "examples/altair8800/z80/include/getchar.inc",
                "examples/brainduck/hello1.b",
                "examples/ibm-pc-xt/snake.asm",
                "examples/ram/RASPinRAM.ram",
                "examples/rasp/RAMinRASP.rasp",
                "examples/ssem/addition.ssem",
                "examples/zx-spectrum/border_stripes.asm",
                "media/altair8800/boot/mdbl.asm",
                "media/altair8800/boot/mdbl.bin",
                "media/altair8800/boot/mdbl-LICENSE.txt",
                "media/README.md",
                "media/zx-spectrum/int-skip/int_skip.tap",
                "media/zx-spectrum/int-skip/int_skip.trd",
                "media/zx-spectrum/int-skip/LICENSE",
                "media/zx-spectrum/sjasmplus/relocation/relocate.tap",
                "media/zx-spectrum/sjasmplus/LICENSE.md",
                "media/zx-spectrum/speccyboot/speccyboot-1.4.rom",
                "media/zx-spectrum/speccyboot/LICENSE.txt",
                "media/zx-spectrum/z80test/z80ccfscr.tap",
                "media/zx-spectrum/z80test/license.txt",
                "media/zx-spectrum-next/test-tools/setautoexec.tap",
                "media/zx-spectrum-next/test-tools/LICENSE");
        List<String> oldLocations = List.of(
                "examples/as-8080", "examples/as-8086", "examples/as-ssem", "examples/as-z80",
                "examples/brainc-brainduck", "examples/ramc-ram", "examples/raspc-rasp",
                "examples/altair8800/boot", "examples/altair8800/cpm-formats.toml");

        for (String file : installedFiles) {
            assertTrue("Missing packaged file " + file, Files.isRegularFile(installation.resolve(file)));
        }
        for (String location : oldLocations) {
            assertFalse("Unexpected packaged path " + location, Files.exists(installation.resolve(location)));
        }
    }

    @Test
    public void raspTapeBindingsSurviveDeviceReorderingAndSchemaSave() throws Exception {
        Path config = saveWithReversedDevices("RandomAccessStoredProgramRASP.toml");
        runRaspWithLoggedTapes(config);
    }

    @Test
    public void oldRaspNumericTapeAssignmentsSurviveDifferentDeviceOrder() throws Exception {
        Path config = runDir.resolve("numeric-rasp.toml");
        String source = Files.readString(installation.resolve("config/RandomAccessStoredProgramRASP.toml"));
        String legacy = source.replace("to_port = \"input\"", numericTapeBinding(0))
                .replace("to_port = \"output\"", numericTapeBinding(1));
        Files.writeString(config, legacy);
        try (FileConfig saved = FileConfig.of(config)) {
            saved.load();
            List<Config> devices = new ArrayList<>(saved.get("DEVICE"));
            Collections.reverse(devices);
            saved.set("DEVICE", devices);
            saved.save();
        }
        String beforeAutomation = Files.readString(config);

        runRaspWithLoggedTapes(config);

        assertEquals(beforeAutomation, Files.readString(config));
    }

    @Test
    public void oldRaspImplicitTapeAssignmentsSurviveSchemaSaveAndDeviceReordering() throws Exception {
        Path config = runDir.resolve("implicit-rasp.toml");
        String source = Files.readString(installation.resolve("config/RandomAccessStoredProgramRASP.toml"));
        Files.writeString(config, source.replace("to_port = \"input\"\n", "").replace("to_port = \"output\"\n", ""));

        reverseDevicesAndSaveSchema(config);
        runRaspWithLoggedTapes(config);

        String saved = Files.readString(config);
        assertTrue(saved.contains("to_port = \"input\""));
        assertTrue(saved.contains("to_port = \"output\""));
    }

    private static String numericTapeBinding(int requiredIndex) {
        return "context_bindings = [{ requester = \"to\", interface = "
                + "\"net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext\", required_index = "
                + requiredIndex + ", provided_index = 0 }]";
    }

    private void runRaspWithLoggedTapes(Path config) throws Exception {
        String source = Files.readString(installation.resolve("examples/rasp/factorial.rasp"));
        writeSource("factorial.rasp", source.replaceFirst("(?im)^org\\s+5\\b", "<input> 5\n$0"));

        normal("--computer-file", config.toString(), "--input-file", "factorial.rasp",
                "--set", file("device:d3ddf28a-b865-41af-986f-bd1b2584a1bc.outputFileName", "input.log"),
                "--set", file("device:c6bbc8b5-fed7-4940-8d08-fb5ecd3f41bc.outputFileName", "output.log"));

        assertEquals("0 5\n", Files.readString(runDir.resolve("input.log")));
        assertEquals("0 120\n", Files.readString(runDir.resolve("output.log")));
    }

    @Test
    public void ramTapeBindingsSurviveDeviceReorderingAndSchemaSave() throws Exception {
        Path config = saveWithReversedDevices("RandomAccessMachineRAM.toml");
        writeSource("echo.ram", "READ 1\nWRITE 1\nHALT\n");
        writeSource("tape.in", "31\n");
        normal("--computer-file", config.toString(), "--input-file", "echo.ram",
                "--set", file("device:57389401-fdf7-4bcd-8a66-f936332273bf.inputFileName", "tape.in"),
                "--set", file("device:c3d76043-bb08-4711-bb8c-14f908fa763b.outputFileName", "output.log"));
        assertEquals("0 31\n", Files.readString(runDir.resolve("output.log")));
    }

    private Path saveWithReversedDevices(String configName) throws Exception {
        Path configPath = Files.copy(installation.resolve("config").resolve(configName), runDir.resolve(configName));
        reverseDevicesAndSaveSchema(configPath);
        return configPath;
    }

    private static void reverseDevicesAndSaveSchema(Path configPath) throws Exception {
        try (ComputerConfig config = ComputerConfig.load(configPath)) {
            var devices = new ArrayList<>(config.getDevices());
            Collections.reverse(devices);
            config.setDevices(devices);
            new Schema(config, new AppSettings(Config.inMemory(), false)).save();
        }
    }

    @Test
    public void opensBundledIbmXtSchema() throws Exception {
        try (ComputerConfig config = ComputerConfig.load(installation.resolve("config/IBMPCXT5160.toml"))) {
            new Schema(config, new AppSettings(Config.inMemory(), false));
        }
    }

    @Test
    public void opensBundledAltairSchemaWithFrontPanel() throws Exception {
        try (ComputerConfig config = ComputerConfig.load(installation.resolve("config/MITSAltair8800.toml"))) {
            new Schema(config, new AppSettings(Config.inMemory(), false));
        }
    }

    @Test
    public void cpmfsUsesTheInstalledStandaloneCatalog() throws Exception {
        assertTrue(Files.isRegularFile(installation.resolve("config/88-dcdd/cpm-formats.toml")));
        try (JarFile jar = new JarFile(installation.resolve("device/88-dcdd.jar").toFile())) {
            assertNull(jar.getJarEntry("cpm-formats.toml"));
        }

        if (nativeLauncher == null) {
            Process tool = start(List.of(installation.resolve("bin/88-dcdd").toString(), "--list-formats"));
            int exitCode = await(tool);
            assertEquals(console(), 0, exitCode);
            assertTrue(console(), console().lines().anyMatch("cpm2-simh"::equals));
        }
    }

    @Test
    public void cpmfsFormatReportsPhysicalImageGeometry() throws Exception {
        assumeFalse("This test runs the installed shell launcher", nativeLauncher != null);
        Process tool = start(List.of(installation.resolve("bin/88-dcdd").toString(),
                "-f", "cpm1-simh", "-i", "blank.dsk", "cpmfs", "format"));
        int exitCode = await(tool);
        assertEquals(console(), 0, exitCode);
        assertEquals(List.of("File size: " + Files.size(runDir.resolve("blank.dsk")),
                "Sector size: 137", "Sectors per track: 32", "Tracks: 77"), Files.readAllLines(log));
    }

    @Test
    public void altairFloppyUsesContext8080OnBothPackagedCpus() throws Exception {
        String context = "net.emustudio.plugins.cpu.intel8080.api.Context8080";
        try (JarFile jar = new JarFile(installation.resolve("device/88-dcdd.jar").toFile())) {
            var descriptor = PluginDescriptor.read(jar);
            assertEquals("MITS 88-DCDD", descriptor.title());
            var requirement = descriptor.requires().orElseThrow().get(0);
            assertEquals(context, requirement.interfaceName());
            assertTrue(requirement.port().isEmpty());
            assertEquals("cpu:8080-cpu", jar.getManifest().getMainAttributes().getValue("Plugin-Dependencies"));
        }
        for (String cpu : List.of("8080-cpu", "z80-cpu")) {
            try (JarFile jar = new JarFile(installation.resolve("cpu/" + cpu + ".jar").toFile())) {
                var descriptor = PluginDescriptor.read(jar);
                assertTrue(descriptor.provides().orElseThrow().stream().anyMatch(
                        entry -> context.equals(entry.interfaceName()) && entry.port().isEmpty()));
            }
        }
        altair(false);
        runDir = temp.newFolder().toPath();
        log = runDir.resolve("console.log");
        altair(true);
    }

    @Test
    public void altairPortConflictStillFailsAfterTheContextLookupSucceeds() throws Exception {
        writeSource("port-conflict.asm", "hlt\n");
        fails("MITS 88-DCDD (port 2) can not be attached to default CPU port 8",
                "--computer-name", ALTAIR, "--input-file", "port-conflict.asm",
                "--set", "device:88-dcdd.port2CPU=8");
    }

    @Test
    public void bundledDescriptorsCoverSelectablePluginsAndStoredSettings() throws Exception {
        Map<String, PluginDescriptor> descriptors = new HashMap<>();
        ConfigFiles.setBasePaths(installation, installation);
        try {
            for (PLUGIN_TYPE type : PLUGIN_TYPE.values()) {
                try (var jars = Files.list(installation.resolve(type.name().toLowerCase(Locale.ROOT)))) {
                    for (Path path : jars.filter(file -> file.toString().endsWith(".jar")).collect(Collectors.toList())) {
                        String name = path.getFileName().toString();
                        if ("intel-8255a.jar".equals(name)) {
                            try (JarFile jar = new JarFile(path.toFile())) {
                                assertNull(jar.getJarEntry(PluginDescriptor.RESOURCE));
                            }
                            continue;
                        }
                        var result = new PluginLoader().loadPlugins(List.of(path.toFile()));
                        try (var loader = result.getClassLoader()) {
                            var plugin = result.getPlugins().get(path.toFile());
                            PluginDescriptor descriptor = plugin.descriptor;
                            assertEquals(path.toString(), type, descriptor.type());
                            assertEquals(descriptor.pluginClass(), plugin.rootClass.getName());
                            assertFalse(path.toString(), descriptor.description().isBlank());
                            try (JarFile jar = new JarFile(path.toFile())) {
                                assertEquals(path.toString(), jar.getManifest().getMainAttributes()
                                        .getValue(Attributes.Name.IMPLEMENTATION_VERSION), descriptor.version());
                                assertNotEquals(path.toString(), "(unknown)", descriptor.copyright());
                                assertTrue(path.toString(), jar.stream().noneMatch(entry ->
                                        entry.getName().endsWith("/version.properties")));
                            }
                            var contracts = new ArrayList<>(descriptor.provides().orElse(List.of()));
                            contracts.addAll(descriptor.requires().orElse(List.of()));
                            for (var contract : contracts) {
                                Class<?> context = loader.loadClass(contract.interfaceName());
                                assertTrue(context.getName(), context.isInterface() && Context.class.isAssignableFrom(context));
                            }
                            descriptors.put(type.name() + "/" + name, descriptor);
                        }
                    }
                }
            }
        } finally {
            Path currentDirectory = Path.of(System.getProperty("user.dir"));
            ConfigFiles.setBasePaths(currentDirectory, currentDirectory);
        }
        try (var configs = Files.list(installation.resolve("config"))) {
            for (Path path : configs.filter(file -> file.toString().endsWith(".toml")).collect(Collectors.toList())) {
                Config computer = new TomlParser().parse(path, FileNotFoundAction.THROW_ERROR);
                for (PLUGIN_TYPE type : PLUGIN_TYPE.values()) {
                    Object section = computer.get(type.name());
                    List<?> plugins = section == null ? List.of() : type == PLUGIN_TYPE.DEVICE
                            ? (List<?>) section : List.of(section);
                    for (Object value : plugins) {
                        Config plugin = (Config) value;
                        String artifact = type.name() + "/" + plugin.get("path");
                        PluginDescriptor descriptor = descriptors.get(artifact);
                        assertNotNull(path + " uses " + artifact, descriptor);
                        Config settings = plugin.get("settings");
                        if (settings != null) {
                            settings.valueMap().forEach((key, stored) -> {
                                var setting = descriptor.settings().get(key);
                                assertNotNull(path + " " + artifact + " is missing settings." + key, setting);
                                setting.edit(stored, null);
                            });
                        }
                    }
                }
            }
        }
    }

    @Test
    public void altairPresetsInterruptWhenTheTransmitterIsEnabledWhileReady() throws Exception {
        writeSource("tx-ready-8080.asm", "lxi sp,0ff00h\nmvi a,31h\nei\nout 10h\nhlt\n"
                + "org 38h\nxra a\nout 10h\nmvi a,'T'\nout 11h\nhlt\n");
        writeSource("tx-ready-z80.asm", "ld sp,0ff00h\nld a,31h\nim 1\nei\nout (10h),a\nhalt\n"
                + "org 38h\nxor a\nout (10h),a\nld a,'T'\nout (11h),a\nhalt\n");
        Files.write(runDir.resolve("adm3A-terminal.in"), new byte[0]);

        normal("--computer-name", ALTAIR, "--input-file", "tx-ready-8080.asm",
                "--set", file("device:adm3A-terminal.outputFileName", "tx-ready-8080.out"));
        assertArrayEquals(new byte[]{'T'}, read("tx-ready-8080.out"));
        normal("--computer-name", ALTAIR_Z80, "--input-file", "tx-ready-z80.asm",
                "--set", file("device:adm3A-terminal.outputFileName", "tx-ready-z80.out"));
        assertArrayEquals(new byte[]{'T'}, read("tx-ready-z80.out"));
    }

    @Test
    public void bundledComputers() throws Exception {
        Map<String, Scenario> cases = new HashMap<>(Map.of(
                BRAIN_DUCK, this::brainDuck,
                ALTAIR, () -> altair(false),
                ALTAIR_Z80, () -> altair(true),
                RAM, this::ram,
                RASP, this::rasp,
                SSEM, this::ssem,
                SPACE_INVADERS, this::spaceInvaders,
                SPECTRUM, this::spectrum,
                SPECTRUM_128, this::spectrum128,
                IBM_XT, this::ibmXt));
        Map.of(
                1, List.of("Sinclair ZX Spectrum 16K", "Sinclair ZX Spectrum 48K Issue 2",
                        "Sinclair ZX Spectrum 48K Issue 3", "Sinclair ZX Spectrum 48K NTSC",
                        "Sinclair ZX Spectrum+", "Timex TC2048", "Didaktik Gama ’89"),
                2, List.of("Amstrad ZX Spectrum +2"),
                4, List.of("Amstrad ZX Spectrum +2A", "Amstrad ZX Spectrum +2B", "Amstrad ZX Spectrum +3")
        ).forEach((pages, models) -> models.forEach(model -> cases.put(model, () -> spectrumBoot(model, pages, false))));
        String pentagon = "Pentagon 128K (1991)";
        cases.put(pentagon, () -> spectrumBoot(pentagon, 2, true));
        try (var configs = Files.list(installation.resolve("config"))) {
            List<String> names = configs.filter(path -> path.toString().endsWith(".toml"))
                    .map(path -> new TomlParser().parse(path, FileNotFoundAction.THROW_ERROR).<String>get("name"))
                    .sorted().collect(Collectors.toList());
            assertEquals(names, cases.keySet().stream().sorted().collect(Collectors.toList()));
        }
        List<Throwable> failures = new ArrayList<>();
        for (String name : cases.keySet().stream().sorted().collect(Collectors.toList())) {
            runDir = temp.newFolder().toPath();
            log = runDir.resolve("console.log");
            try {
                cases.get(name).run();
            } catch (AssertionError | Exception failure) {
                failures.add(new AssertionError("Packaged automation failed for " + name + "\n" + console(), failure));
            }
        }
        MultipleFailureException.assertEmpty(failures);
    }

    private void brainDuck() throws Exception {
        writeSource("echo.b", ",.,.,.");
        byte[] first = {0x41, (byte) 0x80, (byte) 0xff};
        Files.write(runDir.resolve("first.in"), first);
        Path config = runDir.resolve("computer.toml");
        Files.copy(installation.resolve("config/BrainDuck.toml"), config);
        Files.writeString(config, Files.readString(config).replace(
                "outputFileName = \"vt100-terminal.out\"", "outputFileName = \"configured.out\""));
        byte[] configBefore = Files.readAllBytes(config);
        normal("--computer-file", "computer.toml", "--input-file", "echo.b",
                "--set", file("device:0.inputFileName", "first.in"),
                "--set", file("device:0.outputFileName", "first.out"));
        assertArrayEquals(first, read("first.out"));
        assertFalse(Files.exists(runDir.resolve("configured.out")));

        byte[] second = {0x55, (byte) 0xfe, 0x7f};
        Files.write(runDir.resolve("second.in"), second);
        normal("--computer-file", "computer.toml", "--input-file", "echo.b",
                "--set", file("device:VT100-terminal.inputFileName", "second.in"));
        assertArrayEquals(second, read("configured.out"));
        assertArrayEquals(first, read("first.out"));
        assertArrayEquals(configBefore, Files.readAllBytes(config));
    }

    private void altair(boolean z80) throws Exception {
        String program = z80
                ? "in a,(11h)\nout (11h),a\nin a,(13h)\nout (13h),a\n"
                + "xor a\nout (8h),a\nld a,4\nout (9h),a\nin a,(0ah)\nout (11h),a\n"
                + "ld a,80h\nout (9h),a\nld a,5ah\nout (0ah),a\nhalt\n"
                : "in 0ffh\nout 11h\nin 11h\nout 11h\nin 13h\nout 13h\n"
                + "xra a\nout 8h\nmvi a,4\nout 9h\nin 0ah\nout 11h\n"
                + "mvi a,80h\nout 9h\nmvi a,5ah\nout 0ah\nhlt\n";
        writeSource("altair.asm", program);
        Files.write(runDir.resolve("adm3A-terminal.in"), new byte[]{(byte) 0xc3});
        Files.write(runDir.resolve("reader.tape"), new byte[]{(byte) 0xf2});
        byte[] disk = new byte[137 * 32];
        disk[0] = 0x66;
        Files.write(runDir.resolve("floppy.dsk"), disk);
        normal("--computer-name", z80 ? ALTAIR_Z80 : ALTAIR, "--input-file", "altair.asm",
                "--set", file("device:adm3A-terminal.outputFileName", "console.out"),
                "--set", file("device:88-ptr-ptp.inputFileName", "reader.tape"),
                "--set", file("device:88-ptr-ptp.outputFileName", "punch.tape"),
                "--set", file("device:88-dcdd.image0", "floppy.dsk"));
        assertLoggedDescriptor("CPU", "cpu/" + (z80 ? "z80-cpu.jar" : "8080-cpu.jar"));
        assertLoggedDescriptor("Device", "device/88-dcdd.jar");
        assertLoggedDescriptor("Device", "device/adm3A-terminal.jar");
        byte[] expected = z80 ? new byte[]{(byte) 0xc3, 0x66} : new byte[]{0, (byte) 0xc3, 0x66};
        assertArrayEquals(expected, read("console.out"));
        assertArrayEquals(new byte[]{(byte) 0xf2}, read("punch.tape"));
        disk[0] = 0x5a;
        assertArrayEquals(disk, read("floppy.dsk"));
        if (z80) checkBankedMemory();
    }

    private void assertLoggedDescriptor(String role, String artifact) throws Exception {
        try (JarFile jar = new JarFile(installation.resolve(artifact).toFile())) {
            var descriptor = PluginDescriptor.read(jar);
            assertTrue(console(), console().contains(role + ": " + descriptor.title() + ", version " + descriptor.version()));
        }
    }

    private void checkBankedMemory() throws Exception {
        writeSource("banks.asm", "org 0c000h\nld a,(9000h)\nout (11h),a\n"
                + "ld a,12\nout (0feh),a\nld a,1\nout (0feh),a\nld a,(9000h)\nout (11h),a\nhalt\n");
        Files.write(runDir.resolve("bank0.bin"), new byte[]{0x12});
        Files.write(runDir.resolve("bank1.bin"), new byte[]{0x34});
        normal("--computer-name", ALTAIR_Z80, "--input-file", "banks.asm", "--program-location", "0xc000",
                "--set", "cpu.frequency_khz=3500",
                "--set", "memory.banksCount=2", "--set", "memory.commonBoundary=0xc000",
                "--set", file("memory.imageName0", "bank0.bin"), "--set", "memory.imageAddress0=0x9000",
                "--set", file("memory.imageName1", "bank1.bin"), "--set", "memory.imageAddress1=0x9000",
                "--set", "memory.imageBank1=1", "--set", file("device:adm3A-terminal.outputFileName", "bank.out"));
        assertArrayEquals(new byte[]{0x12, 0x34}, read("bank.out"));
    }

    private void ram() throws Exception {
        writeSource("echo.ram", "READ 1\nWRITE 1\nHALT\n");
        writeSource("tape.in", "31\n");
        normal("--computer-name", RAM, "--input-file", "echo.ram",
                "--set", file("device:1.inputFileName", "tape.in"),
                "--set", file("device:c3d76043-bb08-4711-bb8c-14f908fa763b.outputFileName", "tape.out"));
        assertEquals("0 31\n", Files.readString(runDir.resolve("tape.out")));
        assertFalse(Files.exists(runDir.resolve("output_tape.out")));

        writeSource("different.in", "42\n");
        normal("--computer-name", RAM, "--set", file("memory.imageName0", "echo.bram"),
                "--set", file("device:1.inputFileName", "different.in"),
                "--set", file("device:2.outputFileName", "boot.out"));
        assertEquals("0 42\n", Files.readString(runDir.resolve("boot.out")));
    }

    private void rasp() throws Exception {
        writeSource("add.rasp", "ORG 100\nREAD 20\nLOAD 20\nADD 21\nSTORE 22\nWRITE 22\nHALT\n");
        writeSource("tape.in", "23\n");
        writeSource("words.txt", "19\n");
        normal("--computer-name", RASP, "--input-file", "add.rasp",
                "--set", file("memory.dataFileName", "words.txt"), "--set", "memory.dataAddress=21",
                "--set", file("device:0.inputFileName", "tape.in"),
                "--set", file("device:1.outputFileName", "tape.out"));
        assertEquals("0 42\n", Files.readString(runDir.resolve("tape.out")));
        normal("--computer-name", RASP, "--set", file("memory.imageName0", "add.brasp"),
                "--set", file("memory.dataFileName", "words.txt"), "--set", "memory.dataAddress=21",
                "--set", file("device:0.inputFileName", "tape.in"),
                "--set", file("device:1.outputFileName", "boot.out"));
        assertArrayEquals(read("tape.out"), read("boot.out"));
    }

    private void ssem() throws Exception {
        writeSource("result.ssem", "01 LDN 29\n02 STO 30\n03 STP\n");
        // SSEM stores word bits in reverse order. 0xa0000000 represents decimal 5.
        Files.write(runDir.resolve("word.bin"), new byte[]{(byte) 0xa0, 0, 0, 0});
        normal("--computer-name", SSEM, "--input-file", "result.ssem",
                "--set", file("memory.dataFileName", "word.bin"), "--set", "memory.dataAddress=116",
                "--set", file("cpu.outputFileName", "result.out"));
        String snapshot = Files.readString(runDir.resolve("result.out"));
        assertTrue(snapshot, snapshot.startsWith("ACC=0xfffffffb"));
        assertTrue(snapshot, snapshot.lines().anyMatch(line -> line.startsWith("30 * *   *")));
        normal("--computer-name", SSEM, "--set", file("memory.imageName0", "result.bssem"),
                "--set", file("memory.dataFileName", "word.bin"), "--set", "memory.dataAddress=116",
                "--set", file("cpu.outputFileName", "boot.out"));
        assertArrayEquals(read("result.out"), read("boot.out"));
    }

    private void spaceInvaders() throws Exception {
        // Diagnostic ROM copies cabinet port 1 to video memory and starts a sound sample.
        Files.write(runDir.resolve("probe.bin"), new byte[]{
                (byte) 0xdb, 1, 0x32, 0, 0x24,                        // IN 1 / STA 2400h
                0x3e, 0x22, (byte) 0xd3, 3,                          // Enable audio and trigger sample 1
                0x06, (byte) 0xff, 0x05, (byte) 0xc2, 11, 0, 0x76  // Delay, then HLT
        });
        Path samples = Files.createDirectory(runDir.resolve("samples"));
        byte[] pcm = new byte[128];
        for (int i = 0; i < pcm.length; i += 2) pcm[i + 1] = 0x20;
        try (AudioInputStream input = new AudioInputStream(new ByteArrayInputStream(pcm),
                new AudioFormat(48_000, 16, 1, true, false), pcm.length / 2)) {
            AudioSystem.write(input, AudioFileFormat.Type.WAVE, samples.resolve("1.wav").toFile());
        }
        writeSource("controls.txt", "FIRE\n");
        normal("--computer-name", SPACE_INVADERS, "--set", file("memory.imageName0", "probe.bin"),
                "--set", "memory.imageAddress0=0", "--set", file("device:0.inputFileName", "controls.txt"),
                "--set", "device:0.colorOverlay=false", "--set", file("device:0.screenOutputFileName", "frame.png"),
                "--set", file("device:0.soundSamplesDirectory", "samples"),
                "--set", file("device:0.audioOutputFileName", "arcade.pcm"));
        BufferedImage frame = ImageIO.read(runDir.resolve("frame.png").toFile());
        assertEquals(224, frame.getWidth());
        assertEquals(256, frame.getHeight());
        for (int y = 0; y < frame.getHeight(); y++) {
            for (int x = 0; x < frame.getWidth(); x++) {
                assertEquals(x == 0 && (y == 251 || y == 252) ? 0xffffff : 0, frame.getRGB(x, y) & 0xffffff);
            }
        }
        assertPcmSignal("arcade.pcm");
    }

    private void spectrum() throws Exception {
        int[] probe = {
                0xf3,                               // DI
                0x01, 0xfd, 0xff,                   // LD BC,FFFDh
                0x3e, 0, 0xed, 0x79,                // Select AY register 0
                0x06, 0xbf, 0x3e, 0x20, 0xed, 0x79,  // Write tone period
                0x06, 0xff, 0x3e, 7, 0xed, 0x79,     // Select mixer
                0x06, 0xbf, 0x3e, 0x3e, 0xed, 0x79,  // Enable tone on channel A
                0x06, 0xff, 0x3e, 8, 0xed, 0x79,     // Select channel A volume
                0x06, 0xbf, 0x3e, 15, 0xed, 0x79,    // Set volume
                0x3e, 0xff, 0xdb, 0xfe, 0xe6, 0x40,   // Read EAR bit
                0x57,                                // LD D,A
                0x3e, 0xff, 0xdb, 0xfe, 0xe6, 0x40,   // Read EAR bit again
                0xba, 0x28, 0xf7,                     // Loop until the tape changes EAR
                0x3e, 0x81, 0x32, 0, 0x40,           // Write screen bitmap
                0xdb, 0x1f, 0x3c, 0x32, 1, 0x40,     // Store idle Kempston input plus one
                0x3e, 0x47, 0x32, 0, 0x58,           // Write attribute
                0x3e, 0x10, 0xd3, 0xfe,              // Set beeper level
                0x06, 0xff, 0x10, 0xfe, 0x76          // Delay for audio, then HALT
        };
        byte[] rom = new byte[16384];
        for (int i = 0; i < probe.length; i++) rom[i] = (byte) probe[i];
        Files.write(runDir.resolve("probe.rom"), rom);
        Files.write(runDir.resolve("probe.tap"), new byte[]{3, 0, (byte) 0xff, 0x55, (byte) 0xaa});
        normal("--computer-name", SPECTRUM, "--set", file("device:zxspectrum-bus.rom0FileName", "probe.rom"),
                "--set", file("device:audiotape-player.inputFileName", "probe.tap"),
                "--set", file("device:zxspectrum-ula.outputFileName", "probe.scr"),
                "--set", file("device:zxspectrum-ula.audioOutputFileName", "beeper.pcm"),
                "--set", file("device:audio-ay3_8910-chip.outputFileName", "probe.pcm"));
        byte[] screen = new byte[6912];
        screen[0] = (byte) 0x81;
        screen[1] = 1;
        screen[6144] = 0x47;
        assertArrayEquals(screen, read("probe.scr"));
        assertPcmSignal("probe.pcm");
        assertPcmSignal("beeper.pcm");
    }

    private void spectrumBoot(String model, int romPages, boolean beta128) throws Exception {
        byte[] rom = new byte[16384];
        byte[] program = {(byte) 0xf3, 0x3e, 0x52, 0x32, 0, 0x40, 0x76}; // DI, LD A,52h, LD (4000h),A, HALT
        System.arraycopy(program, 0, rom, 0, program.length);
        Files.write(runDir.resolve("boot.rom"), rom);
        List<String> options = new ArrayList<>(List.of("--computer-name", model,
                    "--set", file("device:zxspectrum-ula.outputFileName", "model.scr")));
        for (int page = 0; page < romPages; page++) {
            options.addAll(List.of("--set", file("device:zxspectrum-bus.rom" + page + "FileName", "boot.rom")));
        }
        if (beta128) {
            options.addAll(List.of("--set", file("device:zxspectrum-beta128.romFileName", "boot.rom")));
        }
        normal(options.toArray(new String[0]));
        assertEquals(0x52, read("model.scr")[0]);
    }

    @Test
    public void compiledSpectrumProgramLoadsIntoTheRamPageSelectedByTheGuest() throws Exception {
        byte[] rom = new byte[16384];
        // Three ROM entry points select pages 7, 0, and 3 through the Spectrum paging port.
        byte[] selectPage = {0x01, (byte) 0xfd, 0x7f, 0x3e, 7, (byte) 0xed, 0x79};
        System.arraycopy(selectPage, 0, rom, 0x10, selectPage.length);
        selectPage[4] = 0;
        System.arraycopy(selectPage, 0, rom, 0x20, selectPage.length);
        selectPage[4] = 3;
        System.arraycopy(selectPage, 0, rom, 0x30, selectPage.length);
        Path firmware = Files.write(runDir.resolve("paging.rom"), rom);
        Path source = Files.writeString(runDir.resolve("page.asm"), "org 0c000h\ndb 0a5h,05ah\n");

        int exitCode = runPackagedProbe(PackagedSpectrumLoadProbe.class, firmware, source);

        assertEquals(console(), 0, exitCode);
    }

    @Test
    public void spectrumReportsMissingAndInvalidRomBeforeRunning() throws Exception {
        fails("Cannot read ROM 0:", "--computer-name", SPECTRUM_128,
                "--set", file("device:zxspectrum-bus.rom0FileName", "missing.rom"));
        Files.write(runDir.resolve("bad.rom"), new byte[]{0});
        fails("ROM 0 must contain exactly 16 KiB", "--computer-name", SPECTRUM_128,
                "--set", file("device:zxspectrum-bus.rom0FileName", "bad.rom"));
    }

    private void spectrum128() throws Exception {
        byte[] rom0 = new byte[16384];
        byte[] rom1 = new byte[16384];
        rom0[0x100] = 0x40;
        rom1[0x100] = 0x42;
        byte[] interrupt = {0x3e, 0x36, 0x32, 0x02, (byte) 0xc0, (byte) 0xed, 0x4d};
        System.arraycopy(interrupt, 0, rom1, 0x38, interrupt.length);
        Files.write(runDir.resolve("editor.rom"), rom0);
        Files.write(runDir.resolve("basic.rom"), rom1);
        writeSource("paging.asm", String.join("\n",
                "org 8000h",
                "di",
                "ld sp,0b000h",
                "ld a,(100h)",
                "ld (4000h),a",
                "ld bc,7ffdh",
                "ld a,1fh",
                "out (c),a",
                "ld a,(100h)",
                "ld (0c000h),a",
                "ld a,(4000h)",
                "ld (0c001h),a",
                "ld bc,0fffdh",
                "xor a",
                "out (c),a",
                "ld b,0bfh",
                "ld a,32",
                "out (c),a",
                "ld b,0ffh",
                "ld a,7",
                "out (c),a",
                "ld b,0bfh",
                "ld a,3eh",
                "out (c),a",
                "ld b,0ffh",
                "ld a,8",
                "out (c),a",
                "ld b,0bfh",
                "ld a,15",
                "out (c),a",
                "im 1",
                "ei",
                "wait_int: ld a,(0c002h)",
                "or a",
                "jr z,wait_int",
                "di",
                "halt",
                ""));
        normal("--computer-name", SPECTRUM_128, "--input-file", "paging.asm",
                "--program-location", "32768",
                "--set", file("device:zxspectrum-bus.rom0FileName", "editor.rom"),
                "--set", file("device:zxspectrum-bus.rom1FileName", "basic.rom"),
                "--set", file("device:zxspectrum-ula.outputFileName", "128.scr"),
                "--set", file("device:audio-ay3_8910-chip.outputFileName", "128.pcm"));
        assertArrayEquals(new byte[]{0x42, 0x40, 0x36}, Arrays.copyOf(read("128.scr"), 3));
        assertPcmSignal("128.pcm");
    }

    private void ibmXt() throws Exception {
        byte[] rom = xtFixture("rom", 8192, (byte) 0xff);
        Files.write(runDir.resolve("fixture.rom"), rom);
        Files.write(runDir.resolve("fixture.img"), xtFixture("boot", 360 * 1024, (byte) 0));
        Files.writeString(runDir.resolve("keys.txt"), "\\n");

        for (String display : List.of("CGA", "MDA")) {
            checkFloppyBoot(display, "imageFileName");
        }
        // Select unit 3 and its motor in the DOR, then address that unit in READ DATA.
        // These offsets refer to the controller setup and read_sector in smoke-rom.asm.
        assertEquals(0x1c, rom[0x99] & 0xff);
        assertEquals(0, rom[0x119]);
        rom[0x99] = (byte) 0x8f;
        rom[0x119] = 3;
        Files.write(runDir.resolve("fixture.rom"), rom);
        checkFloppyBoot("CGA", "imageFileNameD");
    }

    @Test
    public void ibmXtStepsFromResetAndStopsAtPhysicalBreakpointsOnBothCpuModels() throws Exception {
        Path rom = Files.write(runDir.resolve("fixture.rom"), xtFixture("rom", 8192, (byte) 0xff));
        Path floppy = Files.write(runDir.resolve("fixture.img"), xtFixture("boot", 360 * 1024, (byte) 0));

        int exitCode = runPackagedProbe(PackagedIbmXtDebuggerProbe.class, rom, floppy);

        assertEquals(console(), 0, exitCode);
    }

    @Test
    public void ibmXtAssemblesAndRuns8086Source() throws Exception {
        Files.write(runDir.resolve("fixture.rom"), xtFixture("rom", 8192, (byte) 0xff));
        writeSource("video.asm", "org 100h\n"
                + "videoWord dw 1f41h\n"
                + "start: mov ax, 2000h\nmov es, ax\n"
                + "xor al, al\nmov es:[0], al\nmov al, es:[0]\ncmp al, 0ffh\njne finish\n"
                + "mov dx, 3d8h\n"
                + "mov al, 9\nout dx, al\n"
                + "mov ax, 0b800h\n"
                + "mov es, ax\n"
                + "mov ax, videoWord\n"
                + "mov es:[0], ax\n"
                + "finish: cli\nhlt\nend start\n");

        normal("--computer-name", IBM_XT, "--input-file", "video.asm",
                "--set", file("device:ibm-xt-board.firmwareFileName", "fixture.rom"),
                "--set", "device:ibm-xt-board.conventionalRamKiB=128",
                "--set", file("device:pc-video.outputFileName", "screen.txt"));
        assertTrue(console(), Files.readString(runDir.resolve("screen.txt")).startsWith("A"));
        assertTrue(Files.isRegularFile(runDir.resolve("video.hex")));

        Process launcher = new ProcessBuilder(installation.resolve("bin/as-8086").toString(),
                "-o", "standalone.hex", "video.asm")
                .directory(runDir.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        int exitCode = await(launcher);
        assertEquals(console(), 0, exitCode);
        assertArrayEquals(read("video.hex"), read("standalone.hex"));
    }

    @Test
    public void ibmXtDetectsAndExercisesTheOptional8087() throws Exception {
        Files.write(runDir.resolve("fixture.rom"), xtFixture("rom", 8192, (byte) 0xff));
        try (var source = getClass().getResourceAsStream("/ibm-xt/diagnostic-8087.asm")) {
            Files.copy(source, runDir.resolve("diagnostic.asm"));
        }
        for (boolean enabled : new boolean[]{true, false}) {
            String screen = "8087-" + enabled + ".txt";
            normal("--computer-name", IBM_XT, "--input-file", "diagnostic.asm",
                    "--set", file("device:ibm-xt-board.firmwareFileName", "fixture.rom"),
                    "--set", "device:i8087.enabled=" + enabled,
                    "--set", file("device:pc-video.outputFileName", screen));
            assertTrue(console(), Files.readString(runDir.resolve(screen)).startsWith(enabled ? "P" : "A"));
        }
    }

    @Test
    public void ibmXtProbesAndExercisesBothComPortsAndAllThreePrinterPorts() throws Exception {
        Files.write(runDir.resolve("fixture.rom"), xtFixture("rom", 8192, (byte) 0xff));
        Files.write(runDir.resolve("serial.in"), new byte[]{(byte) 0xe1});
        try (var source = getClass().getResourceAsStream("/ibm-xt/diagnostic-io.asm")) {
            Files.copy(source, runDir.resolve("diagnostic.asm"));
        }

        normal("--computer-name", IBM_XT, "--input-file", "diagnostic.asm",
                "--set", file("device:ibm-xt-board.firmwareFileName", "fixture.rom"),
                "--set", file("device:pc-video.display", "MDA"),
                "--set", file("device:pc-video.outputFileName", "io-enabled.txt"),
                "--set", file("device:pc-serial-com1.mode", "FILES"),
                "--set", file("device:pc-serial-com1.inputFileName", "serial.in"),
                "--set", file("device:pc-serial-com1.outputFileName", "serial.out"),
                "--set", file("device:pc-serial-com2.mode", "LOOPBACK"),
                "--set", file("device:pc-parallel.captureFile3bc", "3bc.out"),
                "--set", file("device:pc-parallel.captureFile378", "378.out"),
                "--set", file("device:pc-parallel.captureFile278", "278.out"));

        assertTrue(console(), Files.readString(runDir.resolve("io-enabled.txt")).startsWith("P"));
        assertArrayEquals(new byte[]{(byte) 0xff}, read("serial.out"));
        assertArrayEquals(new byte[]{0x00}, read("3bc.out"));
        assertArrayEquals(new byte[]{(byte) 0xff}, read("378.out"));
        assertArrayEquals(new byte[]{(byte) 0x81}, read("278.out"));
    }

    @Test
    public void ibmXtLeavesDisabledSerialAndPrinterPortsUndrivenAndStillBoots() throws Exception {
        Files.write(runDir.resolve("fixture.rom"), xtFixture("rom", 8192, (byte) 0xff));
        Files.write(runDir.resolve("fixture.img"), xtFixture("boot", 360 * 1024, (byte) 0));
        Files.writeString(runDir.resolve("keys.txt"), "\\n");
        try (var source = getClass().getResourceAsStream("/ibm-xt/diagnostic-io.asm")) {
            Files.copy(source, runDir.resolve("diagnostic.asm"));
        }
        List<String> options = List.of("--computer-name", IBM_XT,
                "--set", file("device:ibm-xt-board.firmwareFileName", "fixture.rom"),
                "--set", file("device:pc-video.display", "MDA"),
                "--set", "device:pc-serial-com1.enabled=false",
                "--set", "device:pc-serial-com2.enabled=false",
                "--set", "device:pc-parallel.enabled3bc=false",
                "--set", "device:pc-parallel.enabled378=false",
                "--set", "device:pc-parallel.enabled278=false");

        var diagnostic = new ArrayList<>(options);
        diagnostic.addAll(List.of("--input-file", "diagnostic.asm",
                "--set", file("device:pc-video.outputFileName", "io-disabled.txt")));
        normal(diagnostic.toArray(new String[0]));

        assertTrue(console(), Files.readString(runDir.resolve("io-disabled.txt")).startsWith("A"));

        var boot = new ArrayList<>(options);
        boot.addAll(List.of("--set", file("device:pc-video.outputFileName", "boot-disabled.txt"),
                "--set", file("device:ibm-xt-board.inputFileName", "keys.txt"),
                "--set", "device:ibm-xt-board.inputDelayMillis=120",
                "--set", file("device:pc-floppy.imageFileName", "fixture.img")));
        normal(boot.toArray(new String[0]));

        List<String> screen = Files.readAllLines(runDir.resolve("boot-disabled.txt"));
        assertEquals("XT POST", screen.get(0));
        assertEquals("FLOPPY BOOT!", screen.get(1));
    }

    private void checkFloppyBoot(String display, String imageKey) throws Exception {
        String output = display + "-" + imageKey;
        normal("--computer-name", IBM_XT, "--set", file("device:pc-video.display", display),
                "--set", file("device:ibm-xt-board.firmwareFileName", "fixture.rom"),
                "--set", file("device:pc-floppy." + imageKey, "fixture.img"),
                "--set", file("device:ibm-xt-board.inputFileName", "keys.txt"),
                "--set", "device:ibm-xt-board.inputDelayMillis=120",
                "--set", file("device:pc-video.outputFileName", output + ".txt"));
        List<String> screen = Files.readAllLines(runDir.resolve(output + ".txt"));
        assertEquals("XT POST", screen.get(0));
        assertEquals("FLOPPY BOOT!", screen.get(1));
    }

    @Test
    public void ibmXtBootsTheSectorWrittenToTheFixedDiskBeforeRestart() throws Exception {
        checkFixedDiskBoot(0);
    }

    @Test
    public void ibmXtBootsTheSectorWrittenToTheSecondFixedDiskBeforeRestart() throws Exception {
        checkFixedDiskBoot(1);
    }

    private void checkFixedDiskBoot(int drive) throws Exception {
        byte[] fixture = xtFixture("fixed-rom", 8192, (byte) 0xff);
        fixture[0x1fef] = (byte) (drive << 5);
        Files.write(runDir.resolve("fixture.rom"), fixture);
        byte[] optionRom = new byte[512];
        // A one-block option ROM with RETF and a valid checksum enables the adapter.
        byte[] optionHeader = {0x55, (byte) 0xaa, 1, (byte) 0xcb, 0x35};
        System.arraycopy(optionHeader, 0, optionRom, 0, optionHeader.length);
        Files.write(runDir.resolve("adapter.rom"), optionRom);
        Path fixedDisk = Files.write(runDir.resolve("disk.img"), new byte[20808 * 512]);
        Path otherDisk = Files.write(runDir.resolve("other.img"), new byte[20808 * 512]);

        // The first guest writes its boot sector to a blank disk through the controller and DMA.
        runFixedDiskFixture(drive, "first.txt", false);

        assertEquals("FIXED DISK WRITTEN", Files.readAllLines(runDir.resolve("first.txt")).get(0));
        try (var image = Files.newInputStream(fixedDisk)) {
            byte[] bootSector = image.readNBytes(512);
            assertEquals("First boot signature byte", 0x55, bootSector[510] & 0xff);
            assertEquals("Second boot signature byte", 0xaa, bootSector[511] & 0xff);
        }

        // The next process must load and execute that sector from the same, now protected image.
        runFixedDiskFixture(drive, "second.txt", true);

        assertEquals("FIXED DISK BOOT", Files.readAllLines(runDir.resolve("second.txt")).get(0));
        try (var image = Files.newInputStream(otherDisk)) {
            assertArrayEquals(new byte[512], image.readNBytes(512));
        }
    }

    private void runFixedDiskFixture(int drive, String screen, boolean writeProtected) throws Exception {
        String driveSuffix = drive == 0 ? "" : "1";
        String otherSuffix = drive == 0 ? "1" : "";
        normal("--computer-name", IBM_XT,
                "--set", file("device:ibm-xt-board.firmwareFileName", "fixture.rom"),
                "--set", file("device:pc-floppy.imageFileName", ""),
                "--set", file("device:pc-disk.firmwareFileName", "adapter.rom"),
                "--set", file("device:pc-disk.imageFileName" + driveSuffix, "disk.img"),
                "--set", "device:pc-disk.readOnly" + driveSuffix + "=" + writeProtected,
                "--set", file("device:pc-disk.imageFileName" + otherSuffix, "other.img"),
                "--set", "device:pc-disk.readOnly" + otherSuffix + "=true",
                "--set", file("device:pc-video.outputFileName", screen));
    }

    private byte[] xtFixture(String name, int size, byte fill) throws Exception {
        byte[] image = new byte[size];
        Arrays.fill(image, fill);
        try (var input = getClass().getResourceAsStream("/ibm-xt/smoke-" + name + ".hex");
             var lines = new BufferedReader(new InputStreamReader(input, StandardCharsets.US_ASCII))) {
            int position = 0;
            String line;
            while ((line = lines.readLine()) != null) {
                if (line.startsWith("#")) continue;
                if (line.startsWith("@")) position = Integer.parseInt(line.substring(1), 16);
                else for (String octet : line.split(" ")) image[position++] = (byte) Integer.parseInt(octet, 16);
            }
        }
        return image;
    }

    private void assertPcmSignal(String file) throws Exception {
        byte[] audio = read(file);
        assertEquals(0, audio.length % 4);
        boolean signal = false;
        for (byte sample : audio) signal |= sample != 0;
        assertTrue("Expected audio signal in " + file, signal);
    }

    @Test
    public void failuresHaveNonzeroExitAndActionableDiagnostics() throws Exception {
        writeSource("bad.asm", "unknown_opcode\n");
        fails("Compilation failed", "--computer-name", ALTAIR, "--input-file", "bad.asm");
        assertEquals(0, read("adm3A-terminal.out").length);
        fails("missing.asm", "--computer-name", ALTAIR, "--input-file", "missing.asm");
        fails("missing.in", "--computer-name", BRAIN_DUCK,
                "--set", file("device:0.inputFileName", "missing.in"));
        fails("Unknown --set target", "--computer-name", BRAIN_DUCK, "--set", "device:99.rows=80");
        fails("Ambiguous --set target", "--computer-name", RAM,
                "--set", file("device:abstract-tape.outputFileName", "out"));
        fails("Invalid --set value", "--computer-name", BRAIN_DUCK, "--set", "cpu.key=[");
        fails("requires 32-bit integer", "--computer-name", BRAIN_DUCK, "--set", "device:0.rows=\"bad\"");
        fails("rows must be positive", "--computer-name", BRAIN_DUCK, "--set", "device:0.rows=0");
        fails("is not used", "--computer-name", BRAIN_DUCK, "--set", "device:0.typo=1");
        fails("missing/out.bin", "--computer-name", BRAIN_DUCK,
                "--set", file("device:0.outputFileName", "missing/out.bin"));
        Files.write(runDir.resolve("broken.hex"), new byte[]{1, 2, 3});
        fails("broken.hex", "--computer-name", BRAIN_DUCK, "--set", file("memory.imageName0", "broken.hex"));
        Files.write(runDir.resolve("image.bin"), new byte[]{1, 2, 3});
        fails("Invalid memory image bank", "--computer-name", BRAIN_DUCK,
                "--set", file("memory.imageName0", "image.bin"), "--set", "memory.imageAddress0=0",
                "--set", "memory.imageBank0=1");
    }

    @Test
    public void boundedAndCancelledRunsFinishWithCapturedOutput() throws Exception {
        writeSource("loop.b", "+.+[><]");
        String[] options = {"--computer-name", BRAIN_DUCK, "--input-file", "loop.b",
                "--set", file("device:0.outputFileName", "loop.out")};
        List<String> bounded = new ArrayList<>(List.of(options));
        bounded.addAll(List.of("--waitmax", "150"));
        assertEquals(0, run(bounded.toArray(new String[0])));
        assertTrue(console(), console().contains("Run result: TIMED_OUT"));
        assertArrayEquals(new byte[]{1}, read("loop.out"));

        Files.delete(runDir.resolve("loop.out"));
        Process cancelled = start(options);
        try {
            Path output = runDir.resolve("loop.out");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (cancelled.isAlive() && (!Files.exists(output) || Files.size(output) == 0)
                    && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(console(), cancelled.isAlive());
            assertArrayEquals(new byte[]{1}, read("loop.out"));
            cancelled.destroy();
            assertEquals(143, await(cancelled));
            assertTrue(console(), console().contains("Run result: CANCELLED"));
            assertArrayEquals(new byte[]{1}, read("loop.out"));
        } finally {
            if (cancelled.isAlive()) cancelled.destroyForcibly();
        }
    }

    private void normal(String... options) throws Exception {
        int code = run(options);
        assertEquals(console(), 0, code);
        assertTrue(console(), console().contains("Run result: NORMAL_STOP"));
    }

    private void fails(String message, String... options) throws Exception {
        int code = run(options);
        assertEquals(console(), 1, code);
        assertTrue(console(), console().contains(message));
    }

    private int run(String... options) throws Exception {
        return await(start(options));
    }

    private int await(Process process) throws Exception {
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
            fail("Packaged process did not stop\n" + console());
        }
        return process.exitValue();
    }

    private Process start(String... options) throws Exception {
        String launcher = nativeLauncher == null ? installation.resolve("emuStudio").toString() : nativeLauncher;
        List<String> command = new ArrayList<>(List.of(launcher,
                "automation", "--no-gui"));
        command.addAll(Arrays.asList(options));
        return start(command);
    }

    private Process start(List<String> command) throws Exception {
        ProcessBuilder process = new ProcessBuilder(command).directory(runDir.toFile())
                .redirectErrorStream(true).redirectOutput(log.toFile());
        process.environment().keySet().removeAll(List.of("DISPLAY", "WAYLAND_DISPLAY", "EMUSTUDIO_CONFIG_DIR",
                "EMUSTUDIO_PLUGINS_DIR", "JAVA_OPTS", "EMUSTUDIO_OPTS", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS"));
        process.environment().put("JAVA_HOME", nativeLauncher == null ? System.getProperty("java.home")
                : runDir.resolve("missing-java").toString());
        return process.start();
    }

    private String console() throws Exception {
        return Files.exists(log) ? Files.readString(log) : "";
    }

    private byte[] read(String file) throws Exception {
        return Files.readAllBytes(runDir.resolve(file));
    }

    private int runPackagedProbe(Class<?> probe, Path... files) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Path probeClasses = Path.of(probe.getProtectionDomain().getCodeSource().getLocation().toURI());
        String classpath = probeClasses + File.pathSeparator + installation.resolve("lib/*");
        List<String> command = new ArrayList<>(List.of(java, "-Djava.awt.headless=true", "-ea", "-cp", classpath,
                probe.getName(), installation.toString()));
        for (Path file : files) command.add(file.toString());
        return await(start(command));
    }

    private void writeSource(String name, String content) throws Exception {
        Files.writeString(runDir.resolve(name), content);
    }

    private static String file(String setting, String name) {
        return setting + "=\"" + name + "\"";
    }

    @FunctionalInterface
    private interface Scenario {
        void run() throws Exception;
    }
}
