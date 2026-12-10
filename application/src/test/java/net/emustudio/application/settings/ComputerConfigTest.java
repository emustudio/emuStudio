/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.file.FileConfig;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ComputerConfigTest {

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();
    private ComputerConfig config;

    @Before
    public void setup() throws IOException {
        Path configFile = temporaryFolder.newFile("computer.toml").toPath();
        Files.deleteIfExists(configFile);
        config = ComputerConfig.create(
                "some nice computer!! baby@#$%^&*()./<>?\"'", configFile
        );
    }

    @After
    public void tearDown() {
        config.close();
    }

    @Test
    public void testNewConfigHasEverythingEmpty() {
        assertEquals(config.getName(), "some nice computer!! baby@#$%^&*()./<>?\"'");
        assertTrue(config.getDevices().isEmpty());
        assertTrue(config.getMemory().isEmpty());
        assertTrue(config.getCompiler().isEmpty());
        assertTrue(config.getCPU().isEmpty());
        assertTrue(config.getConnections().isEmpty());
    }

    @Test
    public void testChangePluginConfig() {
        PluginConfig cpu = PluginConfig.create(
                "someId", PLUGIN_TYPE.CPU, "cpu baby", "emptyfile.jar", SchemaPoint.of(10, 10), Config.inMemory()
        );
        config.setCPU(cpu);

        assertEquals(cpu.getPluginId(), "someId");
        assertEquals(cpu.getPluginName(), "cpu baby");
        assertEquals(cpu.getPluginType(), PLUGIN_TYPE.CPU);
        assertEquals(cpu.getPluginFile(), "emptyfile.jar");
        assertEquals(cpu.getSchemaPoint(), SchemaPoint.of(10, 10));

        SchemaPoint newSchemaPoint = SchemaPoint.of(20, 30);
        cpu.setSchemaPoint(newSchemaPoint);
        assertEquals(cpu.getSchemaPoint(), newSchemaPoint);
    }

    @Test
    public void openingSavedPcXtReversesCompilerAndBoardConnections() throws IOException {
        var bend = SchemaPoint.of(30, 40);
        config.setCompiler(plugin("compiler", PLUGIN_TYPE.COMPILER, "as-8086.jar"));
        config.setMemory(plugin("memory", PLUGIN_TYPE.MEMORY, "byte-mem.jar"));
        config.setDevices(List.of(plugin("board", PLUGIN_TYPE.DEVICE, "ibm-xt-board.jar")));
        config.setConnections(List.of(
                PluginConnection.create("compiler", "memory", false, List.of()),
                PluginConnection.create("memory", "board", true, List.of(bend))));
        String original = Files.readString(config.getPath());

        try (ComputerConfig opened = ComputerConfig.load(config.getPath())) {
            List<PluginConnection> connections = opened.getConnections();
            assertConnection(connections.get(0), "memory", "compiler", false, List.of());
            assertConnection(connections.get(1), "board", "memory", false, List.of(bend));
            assertEquals(original, Files.readString(config.getPath()));
            opened.setConnections(connections);
        }
        try (FileConfig saved = FileConfig.of(config.getPath())) {
            saved.load();
            List<Config> connections = saved.get("connections");
            assertEquals("memory", connections.get(0).get("from"));
        }
    }

    @Test
    public void openingSavedSpectrumForAutomationRoutesLoadingThroughTheBus() throws IOException {
        config.setCompiler(plugin("compiler", PLUGIN_TYPE.COMPILER, "as-z80.jar"));
        config.setMemory(plugin("memory", PLUGIN_TYPE.MEMORY, "byte-mem.jar"));
        config.setDevices(List.of(plugin("bus", PLUGIN_TYPE.DEVICE, "zxspectrum-bus.jar")));
        config.setConnections(List.of(
                PluginConnection.create("compiler", "bus", false, List.of(SchemaPoint.of(30, 40))),
                PluginConnection.create("memory", "bus", true, List.of())));
        String original = Files.readString(config.getPath());

        try (ComputerConfig opened = ComputerConfig.loadForAutomation(config.getPath())) {
            assertConnection(opened.getConnections().get(0), "memory", "compiler", false, List.of());
            assertConnection(opened.getConnections().get(1), "memory", "bus", true, List.of());
        }
        assertEquals(original, Files.readString(config.getPath()));
    }

    @Test
    public void oldImplicitTapeOrderIsCapturedBeforeDevicesAreReordered() throws IOException {
        var input = plugin("input-tape", PLUGIN_TYPE.DEVICE, config.getPath().resolveSibling("abstract-tape.jar").toString());
        var output = plugin("output-tape", PLUGIN_TYPE.DEVICE, "devices/abstract-tape.jar");
        var bend = SchemaPoint.of(30, 40);
        config.setCPU(plugin("cpu", PLUGIN_TYPE.CPU, "cpu/rasp-cpu.jar"));
        config.setDevices(List.of(input, output));
        config.setConnections(List.of(PluginConnection.create("output-tape", "cpu", true, List.of(bend)),
                PluginConnection.create("cpu", "input-tape", false, List.of())));

        try (ComputerConfig opened = ComputerConfig.load(config.getPath())) {
            opened.setDevices(List.of(output, input));
            opened.setConnections(opened.getConnections());
        }

        try (ComputerConfig reopened = ComputerConfig.load(config.getPath())) {
            List<PluginConnection> saved = reopened.getConnections();
            assertEquals("input-tape", saved.get(1).connectedPort("cpu", "input").orElseThrow().pluginId);
            assertEquals("output-tape", saved.get(0).connectedPort("cpu", "output").orElseThrow().pluginId);
            assertConnection(saved.get(0), "output-tape", "cpu", true, List.of(bend));
        }
    }

    @Test
    public void numericTapeBindingBeatsDeviceOrderAndFillsAnUncoveredNamedRole() throws IOException {
        var input = plugin("input-tape", PLUGIN_TYPE.DEVICE, "abstract-tape.jar");
        var output = plugin("output-tape", PLUGIN_TYPE.DEVICE, "abstract-tape.jar");
        config.setCPU(plugin("cpu", PLUGIN_TYPE.CPU, "rasp-cpu.jar"));
        config.setDevices(List.of(output, input));
        config.setConnections(List.of(
                PluginConnection.create("cpu", "input-tape", false, List.of(), "input", "default"),
                numericTapeConnection("cpu", "output-tape", 1, 0),
                numericTapeConnection("cpu", "output-tape", 0, 0)));
        String original = Files.readString(config.getPath());

        try (ComputerConfig opened = ComputerConfig.loadForAutomation(config.getPath())) {
            List<PluginConnection> migrated = opened.getConnections();

            assertEquals("input-tape", migrated.get(0).connectedPort("cpu", "input").orElseThrow().pluginId);
            assertEquals("output-tape", migrated.get(1).connectedPort("cpu", "output").orElseThrow().pluginId);
            assertTrue(migrated.get(2).connectedPort("cpu", "input").isEmpty());
            assertFalse(migrated.stream().anyMatch(connection -> connection.getConfig().contains("context_bindings")));
        }
        assertEquals(original, Files.readString(config.getPath()));
    }

    @Test
    public void blockedNamedWireDoesNotDiscardAValidNumericTapeAssignment() throws IOException {
        config.setCPU(plugin("cpu", PLUGIN_TYPE.CPU, "rasp-cpu.jar"));
        config.setDevices(List.of(
                plugin("blocked-tape", PLUGIN_TYPE.DEVICE, "abstract-tape.jar"),
                plugin("wired-tape", PLUGIN_TYPE.DEVICE, "abstract-tape.jar")));
        config.setConnections(List.of(
                PluginConnection.create("blocked-tape", "cpu", false, List.of(), "default", "input"),
                numericTapeConnection("cpu", "wired-tape", 0, 0)));

        try (ComputerConfig opened = ComputerConfig.loadForAutomation(config.getPath())) {
            List<PluginConnection> migrated = opened.getConnections();

            assertEquals("input", migrated.get(0).getToPort());
            assertTrue(migrated.get(0).connectedPort("cpu", "input").isEmpty());
            assertEquals("wired-tape", migrated.get(1).connectedPort("cpu", "input").orElseThrow().pluginId);
            assertTrue(migrated.stream().noneMatch(connection -> connection.connectedPort("cpu", "output").isPresent()));
        }
    }

    @Test
    public void oneMixedWirePreservesBothTheNamedAndNumericTapeRoles() throws IOException {
        var bend = SchemaPoint.of(30, 40);
        config.setCPU(plugin("cpu", PLUGIN_TYPE.CPU, "rasp-cpu.jar"));
        config.setDevices(List.of(plugin("tape", PLUGIN_TYPE.DEVICE, "abstract-tape.jar")));
        var connection = PluginConnection.create("cpu", "tape", true, List.of(bend), "input", "default");
        connection.getConfig().set("context_bindings", numericTapeConnection("cpu", "tape", 1, 0)
                .getConfig().get("context_bindings"));
        config.setConnections(List.of(connection));

        try (ComputerConfig opened = ComputerConfig.loadForAutomation(config.getPath())) {
            List<PluginConnection> migrated = opened.getConnections();

            assertEquals(List.of("input", "output"), migrated.stream().map(PluginConnection::getFromPort)
                    .collect(java.util.stream.Collectors.toList()));
            assertConnection(migrated.get(0), "cpu", "tape", true, List.of(bend));
            assertConnection(migrated.get(1), "cpu", "tape", true, List.of(bend));
            assertFalse(migrated.stream().anyMatch(wire -> wire.getConfig().contains("context_bindings")));
        }
    }

    @Test
    public void validatesNumericRecordEvenWhenNamedPortOverridesIt() throws IOException {
        config.setCPU(plugin("cpu", PLUGIN_TYPE.CPU, "rasp-cpu.jar"));
        config.setDevices(List.of(plugin("tape", PLUGIN_TYPE.DEVICE, "abstract-tape.jar")));
        config.setConnections(List.of(
                PluginConnection.create("cpu", "tape", false, List.of(), "input", "default"),
                numericTapeConnection("cpu", "tape", 0, 1)));
        String original = Files.readString(config.getPath());

        var failure = assertThrows(IllegalArgumentException.class, () -> ComputerConfig.load(config.getPath()));

        assertTrue(failure.getMessage().contains("Cannot migrate tape port input from cpu to tape"));
        assertEquals(original, Files.readString(config.getPath()));
    }

    @Test
    public void clearingTheLastNamedTapePortStaysClearedAfterSchemaSave() throws IOException {
        var cpu = plugin("cpu", PLUGIN_TYPE.CPU, "rasp-cpu.jar");
        var tape = plugin("tape", PLUGIN_TYPE.DEVICE, "abstract-tape.jar");
        config.setCPU(cpu);
        config.setDevices(List.of(tape));
        config.setConnections(List.of(PluginConnection.create("cpu", "tape", false, List.of(), "input", "default")));

        try (ComputerConfig opened = ComputerConfig.load(config.getPath())) {
            opened.setSchema(null, cpu, null, List.of(tape),
                    List.of(PluginConnection.create("cpu", "tape", false, List.of())));
        }

        try (ComputerConfig reopened = ComputerConfig.load(config.getPath())) {
            PluginConnection saved = reopened.getConnections().get(0);
            assertTrue(saved.isOrdinary());
            assertTrue(saved.connectedPort("cpu", "input").isEmpty());
            assertEquals("default", saved.getConfig().get("from_port"));
        }
    }

    @Test
    public void implicitMigrationDoesNotSkipADisconnectedTapeInRegistrationOrder() throws IOException {
        config.setCPU(plugin("cpu", PLUGIN_TYPE.CPU, "rasp-cpu.jar"));
        config.setDevices(List.of(
                plugin("unconnected", PLUGIN_TYPE.DEVICE, "abstract-tape.jar"),
                plugin("second", PLUGIN_TYPE.DEVICE, "abstract-tape.jar"),
                plugin("third", PLUGIN_TYPE.DEVICE, "abstract-tape.jar")));
        config.setConnections(List.of(PluginConnection.create("cpu", "second", false, List.of()),
                PluginConnection.create("cpu", "third", false, List.of())));

        try (ComputerConfig opened = ComputerConfig.loadForAutomation(config.getPath())) {
            List<PluginConnection> migrated = opened.getConnections();

            assertEquals("second", migrated.get(0).connectedPort("cpu", "output").orElseThrow().pluginId);
            assertTrue(migrated.stream().noneMatch(connection -> connection.connectedPort("cpu", "input").isPresent()));
        }
    }

    @Test
    public void invalidNumericAssignmentFailsWithoutChangingTheFile() throws IOException {
        config.setCPU(plugin("cpu", PLUGIN_TYPE.CPU, "rasp-cpu.jar"));
        config.setDevices(List.of(plugin("tape", PLUGIN_TYPE.DEVICE, "abstract-tape.jar")));
        config.setConnections(List.of(numericTapeConnection("cpu", "tape", 0, 1)));
        String original = Files.readString(config.getPath());

        var failure = assertThrows(IllegalArgumentException.class, () -> ComputerConfig.load(config.getPath()));

        assertTrue(failure.getMessage().contains("Cannot migrate tape port input from cpu to tape"));
        assertEquals(original, Files.readString(config.getPath()));
    }

    private static PluginConnection numericTapeConnection(String cpu, String tape, int requiredIndex, int providedIndex) {
        PluginConnection connection = PluginConnection.create(cpu, tape, false, List.of());
        Config binding = connection.getConfig().createSubConfig();
        binding.set("requester", "from");
        binding.set("interface", "net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext");
        binding.set("required_index", requiredIndex);
        binding.set("provided_index", providedIndex);
        connection.getConfig().set("context_bindings", List.of(binding));
        return connection;
    }

    private static PluginConfig plugin(String id, PLUGIN_TYPE type, String file) {
        return PluginConfig.create(id, type, id, file, SchemaPoint.of(0, 0), Config.inMemory());
    }

    private static void assertConnection(PluginConnection connection, String from, String to, boolean bidirectional,
                                         List<SchemaPoint> points) {
        assertEquals(from, connection.getFromPluginId());
        assertEquals(to, connection.getToPluginId());
        assertEquals(bidirectional, connection.isBidirectional());
        assertEquals(points, connection.getSchemaPoints());
    }

    @Test
    public void copyToPreservesDebuggerSettings() throws IOException {
        config.getConfig().set("debugger.watches", List.of("A + 1"));
        Path target = config.getPath().resolveSibling("renamed.toml");
        try (ComputerConfig copy = ComputerConfig.create("Renamed", target)) {
            config.copyTo(copy);
        }
        try (ComputerConfig copy = ComputerConfig.load(target)) {
            assertEquals("Renamed", copy.getName());
            assertEquals(List.of("A + 1"), copy.getConfig().get("debugger.watches"));
        }
    }
}
