/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

public class ComputerConfigTest {
    private static final String NAME = "some nice computer!! baby@#$%^&*()./<>?\"'";

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private ComputerConfig config;

    @Before
    public void setUp() throws IOException {
        config = ComputerConfig.create(NAME, temporaryFolder.getRoot().toPath().resolve("computer.toml"));
    }

    @After
    public void tearDown() {
        config.close();
    }

    @Test
    public void newConfigurationContainsOnlyItsName() {
        assertEquals(NAME, config.getName());
        assertTrue(config.getCompiler().isEmpty());
        assertTrue(config.getCPU().isEmpty());
        assertTrue(config.getMemory().isEmpty());
        assertTrue(config.getDevices().isEmpty());
        assertTrue(config.getConnections().isEmpty());
    }

    @Test
    public void savedSchemaReplacesOldPortIdsAndReloadsWithResolvedPluginPaths() {
        Path absoluteJar = temporaryFolder.getRoot().toPath().resolve("tape.jar").toAbsolutePath();
        PluginConfig cpu = plugin("cpu", PLUGIN_TYPE.CPU, "rasp-cpu.jar");
        cpu.setSchemaPoint(SchemaPoint.of(20, 30));
        PluginConfig tape = plugin("tape", PLUGIN_TYPE.DEVICE, absoluteJar.toString());
        List<SchemaPoint> bends = List.of(SchemaPoint.of(10, 20), SchemaPoint.of(30, 40));
        config.setConnections(List.of(PluginConnection.create("cpu", "tape", false, List.of(), "input", "default")));

        try (ComputerConfig opened = ComputerConfig.load(config.getPath())) {
            opened.setSchema(null, cpu, null, List.of(tape),
                    List.of(PluginConnection.create("cpu", "tape", true, bends, "default", "default")));
        }

        try (ComputerConfig reopened = ComputerConfig.load(config.getPath())) {
            PluginConfig savedCpu = reopened.getCPU().orElseThrow();
            PluginConnection connection = reopened.getConnections().get(0);
            assertEquals(Path.of(System.getProperty("user.dir"), "cpu", "rasp-cpu.jar"), savedCpu.getPluginPath());
            assertEquals(SchemaPoint.of(20, 30), savedCpu.getSchemaPoint());
            assertEquals(absoluteJar, reopened.getDevices().get(0).getPluginPath());
            assertEquals("tape", connection.getToPluginId());
            assertTrue(connection.isBidirectional());
            assertEquals(bends, connection.getSchemaPoints());
            assertTrue(connection.isOrdinary());
            assertTrue(connection.connectedPort("cpu", "input").isEmpty());
            assertFalse(connection.getConfig().contains("from_port"));
            assertFalse(connection.getConfig().contains("to_port"));
        }
    }

    @Test
    public void schemaPointParsingTrimsCoordinatesAndRejectsMalformedText() {
        SchemaPoint parsed = SchemaPoint.parse("   30   , 5   ");

        assertEquals(SchemaPoint.of(30, 5), parsed);
        assertThrows(IndexOutOfBoundsException.class, () -> SchemaPoint.parse("10,"));
        assertThrows(NumberFormatException.class, () -> SchemaPoint.parse(",30"));
        assertThrows(NumberFormatException.class, () -> SchemaPoint.parse(""));
        assertThrows(NumberFormatException.class, () -> SchemaPoint.parse("non,sense"));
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

    private static PluginConfig plugin(String id, PLUGIN_TYPE type, String file) {
        return PluginConfig.create(id, type, id, file, SchemaPoint.of(0, 0), Config.inMemory());
    }
}
