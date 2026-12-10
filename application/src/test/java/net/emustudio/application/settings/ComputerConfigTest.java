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
    public void savingAnOrdinaryConnectionOmitsDefaultPortIds() throws IOException {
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
            assertFalse(saved.getConfig().contains("from_port"));
            assertFalse(saved.getConfig().contains("to_port"));
        }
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
