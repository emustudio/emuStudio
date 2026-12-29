/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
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
                "someId", PluginDescriptor.Type.CPU, "cpu baby", "emptyfile.jar", SchemaPoint.of(10, 10), Config.inMemory()
        );
        config.setCPU(cpu);

        assertEquals(cpu.getPluginId(), "someId");
        assertEquals(cpu.getPluginName(), "cpu baby");
        assertEquals(cpu.getPluginType(), PluginDescriptor.Type.CPU);
        assertEquals(cpu.getPluginFile(), "emptyfile.jar");
        assertEquals(cpu.getSchemaPoint(), SchemaPoint.of(10, 10));

        SchemaPoint newSchemaPoint = SchemaPoint.of(20, 30);
        cpu.setSchemaPoint(newSchemaPoint);
        assertEquals(cpu.getSchemaPoint(), newSchemaPoint);
    }

    @Test
    public void testOldAltairDisksAreMigrated() throws IOException {
        String content = String.join("\n",
                "name = \"Altair\"",
                "[[DEVICE]]", "type = \"DEVICE\"", "path = \"88-dcdd.jar\"", "settings = { }",
                "[[DEVICE]]", "type = \"DEVICE\"", "path = \"88-mds.jar\"",
                "[[DEVICE]]", "type = \"DEVICE\"", "path = \"88-hdsk.jar\"", "settings = { controllerType = \"MITS\" }",
                "[[DEVICE]]", "type = \"DEVICE\"", "path = \"88-hdsk.jar\"", "settings = { controller_type = \"SIMH\" }"
        );
        Path file = Files.writeString(temporaryFolder.newFile("old.toml").toPath(), content);

        try (ComputerConfig computer = ComputerConfig.load(file)) {
            assertAltairDisksAreMigrated(computer);
            assertEquals(content, Files.readString(file));
            computer.save();
        }
        assertTrue(Files.readString(file).contains("88-floppy.jar"));
        try (ComputerConfig computer = ComputerConfig.load(file)) {
            assertAltairDisksAreMigrated(computer);
        }
    }

    private static void assertAltairDisksAreMigrated(ComputerConfig computer) {
        List<PluginConfig> devices = computer.getDevices();
        assertEquals(
                List.of("88-floppy.jar", "88-floppy.jar", "88-hdsk.jar", "88-hdsk.jar"),
                devices.stream().map(PluginConfig::getPluginFile).collect(Collectors.toList())
        );
        assertTrue(devices.get(0).getPluginSettings().isEmpty());
        assertEquals("MDS", devices.get(1).getPluginSettings().get("controller_type"));
        assertEquals(Map.of("controller_type", "MITS"), devices.get(2).getPluginSettings().valueMap());
        assertEquals(Map.of("controller_type", "SIMH"), devices.get(3).getPluginSettings().valueMap());
    }
}
