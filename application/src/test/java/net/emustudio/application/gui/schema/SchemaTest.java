/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.gui.schema;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.schema.elements.ConnectionLine;
import net.emustudio.application.gui.schema.elements.Element;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.*;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static net.emustudio.application.settings.PluginSettingsImplTest.DESCRIPTOR;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SchemaTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final AppSettings appSettings = new AppSettings(Config.inMemory(), RunMode.GUI);
    private ComputerConfig config;

    @Before
    public void setUp() throws Exception {
        config = ComputerConfig.create("Test", folder.getRoot().toPath().resolve("computer.toml"));
    }

    @After
    public void tearDown() {
        config.close();
    }

    @Test
    public void testPlacedPluginGetsTheDeclaredDefaults() {
        Schema schema = new Schema(config, appSettings);
        schema.setCpuElement(new Point(100, 100), "cpu.jar", DESCRIPTOR);
        schema.save();

        PluginConfig cpu = config.getCPU().orElseThrow();
        assertEquals("Test", cpu.getPluginName());
        assertEquals("hello", cpu.getPluginSettings().get("text"));
        assertEquals(List.of("a.dsk", "b.dsk"), cpu.getPluginSettings().get("disks"));
    }

    @Test
    public void testSettingsChangeWhenTheSchemaIsSaved() {
        Config settings = Config.inMemory();
        settings.set("text", "old");
        config.setCPU(PluginConfig.create("cpu", PluginDescriptor.Type.CPU, "CPU", "cpu.jar", SchemaPoint.of(100, 100), settings));
        Schema schema = new Schema(config, appSettings);
        Element cpu = schema.getAllElements().get(0);

        cpu.getPluginSettings().set("text", "new");
        assertEquals("old", config.getCPU().orElseThrow().getPluginSettings().get("text"));

        schema.save();
        assertEquals("new", config.getCPU().orElseThrow().getPluginSettings().get("text"));
    }

    private static final String DEVICE = "net.emustudio.emulib.plugin.device.DeviceContext";
    private static final PluginDescriptor CPU = PluginDescriptor.parse(
            "type: cpu\npluginClass: test.Plugin\ntitle: CPU\nversion: 1.0.0\nrequires:\n"
                    + "  - {context: " + DEVICE + ", id: input, label: Input tape}\n"
                    + "  - {context: " + DEVICE + ", id: output, label: Output tape}\n",
            "cpu"
    );
    private static final PluginDescriptor TAPE = PluginDescriptor.parse(
            "type: device\npluginClass: test.Plugin\ntitle: Tape\nversion: 1.0.0\ncategory: storage\nprovides:\n"
                    + "  - {context: " + DEVICE + "}\n",
            "tape"
    );

    private void tapeComputer() {
        config.setCPU(PluginConfig.create("cpu", PluginDescriptor.Type.CPU, "CPU", "cpu.jar", SchemaPoint.of(100, 100), Config.inMemory()));
        config.setDevices(List.of(
                PluginConfig.create("in", PluginDescriptor.Type.DEVICE, "In", "tape.jar", SchemaPoint.of(50, 200), Config.inMemory()),
                PluginConfig.create("out", PluginDescriptor.Type.DEVICE, "Out", "tape.jar", SchemaPoint.of(150, 200), Config.inMemory())
        ));
    }

    private Schema schema() {
        return new Schema(config, appSettings, (type, file) -> {
            if (file.equals("broken.jar")) {
                throw new IllegalArgumentException("broken.jar: no descriptor");
            }
            return file.equals("cpu.jar") ? CPU : TAPE;
        });
    }

    @Test
    public void testConnectionIdsSurviveOpeningAndSaving() {
        tapeComputer();
        config.setConnections(List.of(
                PluginConnection.create("cpu", "in", false, List.of(), "input", "default"),
                PluginConnection.create("out", "cpu", true, List.of(), "default", "output")
        ));

        Schema schema = schema();
        ConnectionLine line = schema.getConnectionLines().get(0);
        assertEquals("input", line.getFromPort());
        assertEquals("output", schema.getConnectionLines().get(1).getToPort());
        assertTrue(schema.getProblems().isEmpty());

        line.setPorts("input", "data");
        schema.save();

        List<PluginConnection> saved = config.getConnections();
        assertEquals(List.of("input", "default"), List.of(saved.get(0).getFromPort(), saved.get(1).getFromPort()));
        assertEquals(List.of("data", "output"), List.of(saved.get(0).getToPort(), saved.get(1).getToPort()));
    }

    @Test
    public void testProblemsAreShownOnPlugins() {
        tapeComputer();
        config.setCompiler(PluginConfig.create(
                "compiler", PluginDescriptor.Type.COMPILER, "Compiler", "broken.jar", SchemaPoint.of(100, 10), Config.inMemory()
        ));
        config.setConnections(List.of(
                PluginConnection.create("cpu", "in", false, List.of(), "input", "default"),
                PluginConnection.create("cpu", "out", false, List.of())
        ));

        Map<String, List<String>> problems = schema().getProblems().entrySet().stream()
                .collect(Collectors.toMap(e -> e.getKey().getPluginName(), Map.Entry::getValue));

        assertEquals(Map.of(
                "CPU", List.of("Output tape is not connected"),
                "Compiler", List.of("Cannot read the plugin: broken.jar: no descriptor")
        ), problems);
    }

    @Test
    public void testInvalidIdIsReplacedOnlyAtItsEnd() {
        tapeComputer();
        PluginConnection connection = PluginConnection.create("cpu", "in", false, List.of(), "input", "default");
        connection.getConfig().set("to_port", "Tape");
        config.setConnections(List.of(connection, PluginConnection.create("cpu", "out", false, List.of(), "output", "default")));

        Schema schema = schema();
        ConnectionLine line = schema.getConnectionLines().get(0);
        assertEquals(List.of("input", "default"), List.of(line.getFromPort(), line.getToPort()));
        assertEquals(
                List.of("Connection to CPU: Invalid connection ID 'Tape'. Use up to 32 lowercase letters, digits or hyphens, "
                        + "starting with a letter. Using 'default' until you set it; double-click the connection."),
                schema.getProblems().get(line.getTo())
        );

        line.setPorts("input", "default");
        assertTrue(schema.getProblems().isEmpty());
        schema.save();
        assertEquals("input", config.getConnections().get(0).getFromPort());
    }

    @Test
    public void testRemovingTheCompilerKeepsTheCpu() {
        tapeComputer();
        config.setCompiler(PluginConfig.create(
                "compiler", PluginDescriptor.Type.COMPILER, "Compiler", "broken.jar", SchemaPoint.of(100, 10), Config.inMemory()
        ));
        Schema schema = schema();
        Element compiler = schema.getAllElements().stream()
                .filter(e -> e.getPluginName().equals("Compiler")).findFirst().orElseThrow();

        schema.removeElement(compiler);

        assertEquals(List.of("CPU", "In", "Out"),
                schema.getAllElements().stream().map(Element::getPluginName).sorted().collect(Collectors.toList()));
        assertTrue(schema.getProblems().keySet().stream().noneMatch(e -> e == compiler));
    }
}
