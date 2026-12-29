/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.ui.Dialogs;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static net.emustudio.application.settings.PluginSettingsImplTest.DESCRIPTOR;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
        schema.addElement(PluginDescriptor.Type.CPU, new Point(100, 100), "cpu.jar", DESCRIPTOR);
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
    public void testAddedCpuReplacesTheOldOneAndKeepsItsConnections() {
        tapeComputer();
        config.setConnections(List.of(PluginConnection.create("cpu", "in", false, List.of(), "input", "default")));
        Schema schema = schema();

        schema.addElement(PluginDescriptor.Type.CPU, new Point(100, 100), "new.jar", CPU);
        schema.save();

        PluginConfig cpu = config.getCPU().orElseThrow();
        assertEquals("new.jar", cpu.getPluginFile());
        assertEquals(1, config.getConnections().size());
        assertEquals(cpu.getPluginId(), config.getConnections().get(0).getFromPluginId());
        assertEquals("in", config.getConnections().get(0).getToPluginId());
    }

    @Test
    public void testAddedDeviceKeepsTheOthers() {
        tapeComputer();
        Schema schema = schema();

        schema.addElement(PluginDescriptor.Type.DEVICE, new Point(250, 200), "new.jar", TAPE);
        schema.save();

        assertEquals(
                List.of("tape.jar", "tape.jar", "new.jar"),
                config.getDevices().stream().map(PluginConfig::getPluginFile).collect(Collectors.toList())
        );
    }

    @Test
    public void testStraightSelectionSelectsTheLineItCrosses() {
        config.setCPU(PluginConfig.create("cpu", PluginDescriptor.Type.CPU, "CPU", "cpu.jar", SchemaPoint.of(100, 100), Config.inMemory()));
        config.setDevices(List.of(PluginConfig.create(
                "in", PluginDescriptor.Type.DEVICE, "In", "tape.jar", SchemaPoint.of(500, 100), Config.inMemory()
        )));
        config.setConnections(List.of(PluginConnection.create("cpu", "in", false, List.of())));
        Schema schema = schema();
        ConnectionLine line = schema.getConnectionLines().get(0);

        schema.select(300, 50, 0, 100);
        assertTrue(line.isSelected());
        schema.select(300, 50, 0, 40);
        assertFalse(line.isSelected());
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

    @Test
    public void testMovedNodePushesTheOthersAside() {
        Schema schema = devices(new Point(100, 100), new Point(300, 100), new Point(480, 100), new Point(300, 300));
        List<Element> nodes = schema.getAllElements();

        schema.moveElement(nodes.get(0), new Point(220, 100));

        assertEquals(new Point(220, 100), location(nodes.get(0)));
        assertTrue(nodes.get(0).getRectangle().getMaxX() < nodes.get(1).getRectangle().x);
        assertTrue(nodes.get(1).getRectangle().getMaxX() < nodes.get(2).getRectangle().x);
        assertEquals(0, nodes.get(1).getX() % appSettings.getSchemaGridGap());
        assertEquals(0, nodes.get(2).getX() % appSettings.getSchemaGridGap());
        assertEquals("a node out of the way stays", new Point(300, 300), location(nodes.get(3)));
    }

    @Test
    public void testDiagonalMovePushesOnlyNodesOnItsPath() {
        Schema schema = devices(new Point(100, 100), new Point(400, 300), new Point(400, 120));
        List<Element> nodes = schema.getAllElements();

        schema.moveElement(nodes.get(0), new Point(700, 500));

        assertEquals(new Point(700, 500), location(nodes.get(0)));
        assertTrue(nodes.get(0).getRectangle().getMaxX() < nodes.get(1).getRectangle().x);
        assertEquals(300, nodes.get(1).getY());
        assertEquals(new Point(400, 120), location(nodes.get(2)));
    }

    @Test
    public void testResizedNodePushesTheOthersAndKeepsItsSize() {
        Schema schema = devices(new Point(100, 100), new Point(300, 100));
        Element resized = schema.getAllElements().get(0);
        Element pushed = schema.getAllElements().get(1);
        Rectangle original = resized.getRectangle();

        schema.resizeElement(resized, Element.Border.RIGHT, new Point(301, 100));
        schema.save();

        Rectangle expected = new Rectangle(original.x, original.y, 301 - original.x, original.height);
        assertEquals(expected, resized.getRectangle());
        assertTrue(expected.getMaxX() < pushed.getRectangle().x);
        Schema reopened = schema();
        measure(reopened);
        assertEquals(expected, reopened.getAllElements().get(0).getRectangle());
    }

    @Test
    public void testNarrowedNodeWithLongTitlePushesTheNodeBelow() {
        config.setDevices(List.of(
                PluginConfig.create("long", PluginDescriptor.Type.DEVICE, "Long", "long.jar", SchemaPoint.of(300, 100), Config.inMemory()),
                PluginConfig.create("below", PluginDescriptor.Type.DEVICE, "Below", "tape.jar", SchemaPoint.of(140, 200), Config.inMemory())
        ));
        config.getDevices().get(0).setSchemaSize(500, 0);
        PluginDescriptor longTitle = PluginDescriptor.parse(
                "type: device\npluginClass: test.Plugin\ntitle: One two three four five six seven eight nine ten eleven\n"
                        + "version: 1.0.0\ncategory: storage\n", "long"
        );
        Schema schema = new Schema(config, appSettings, (type, file) -> file.equals("long.jar") ? longTitle : TAPE);
        measure(schema);
        Element narrowed = schema.getAllElements().get(0);
        Element below = schema.getAllElements().get(1);
        Rectangle original = narrowed.getRectangle();
        assertFalse(original.intersects(below.getRectangle()));

        schema.resizeElement(narrowed, Element.Border.RIGHT, new Point(original.x, 100));

        Rectangle resized = narrowed.getRectangle();
        assertEquals(original.getLocation(), resized.getLocation());
        assertTrue(resized + " does not reach the node below", resized.getMaxY() > 200 - below.getHeight() / 2.0);
        assertEquals("pushed only down", 140, below.getX());
        assertTrue(resized.getMaxY() < below.getRectangle().y);

        measure(schema);
        assertEquals("repaint does not change the size", resized, narrowed.getRectangle());
    }

    @Test
    public void testLongTitlesOfSavedSchemaMakeRoomForThemselves() {
        PluginDescriptor longTitle = PluginDescriptor.parse(
                "type: device\npluginClass: test.Plugin\ntitle: One two three four five six seven eight nine ten eleven\n"
                        + "version: 1.0.0\ncategory: storage\n", "long"
        );
        List<PluginConfig> devices = new ArrayList<>();
        // boxes with one line are 54 pixels high
        for (Point place : List.of(new Point(300, 200), new Point(300, 260), new Point(300, 320), new Point(600, 260))) {
            devices.add(PluginConfig.create(
                    "device" + devices.size(), PluginDescriptor.Type.DEVICE, "Device",
                    place.y == 320 || place.x == 600 ? "tape.jar" : "long.jar", SchemaPoint.of(place.x, place.y), Config.inMemory()
            ));
        }
        config.setDevices(devices);
        Schema schema = new Schema(config, appSettings, (type, file) -> file.equals("long.jar") ? longTitle : TAPE);

        measure(schema);

        List<Element> nodes = schema.getAllElements();
        assertTrue(nodes.get(0).getRectangle().getMaxY() < nodes.get(1).getRectangle().y);
        assertTrue(nodes.get(1).getRectangle().getMaxY() < nodes.get(2).getRectangle().y);
        assertEquals("a node out of the way stays", new Point(600, 260), location(nodes.get(3)));

        List<Rectangle> places = nodes.stream().map(Element::getRectangle).collect(Collectors.toList());
        measure(schema);
        assertEquals("repaint moves nothing", places, nodes.stream().map(Element::getRectangle).collect(Collectors.toList()));
    }

    @Test
    public void testWindowOptionsAreSavedWithTheSchema() {
        Schema schema = devices(new Point(100, 100));

        schema.getAllElements().get(0).getWindowOptions().setAlwaysOnTop(true);
        schema.save();

        assertTrue(schema().getAllElements().get(0).getWindowOptions().isAlwaysOnTop());
    }

    @Test
    public void testLongTitleIsBrokenIntoLines() {
        PluginDescriptor memory = PluginDescriptor.parse(
                "type: device\npluginClass: test.Plugin\ntitle: SSEM memory (Williams\u2013Kilburn tube)\nversion: 1.0.0\n"
                        + "category: storage\n", "memory"
        );
        tapeComputer();
        Schema schema = new Schema(config, appSettings, (type, file) -> file.equals("cpu.jar") ? CPU : memory);

        measure(schema);

        Rectangle shortTitle = schema.getAllElements().get(0).getRectangle();
        Rectangle longTitle = schema.getAllElements().get(1).getRectangle();
        assertTrue(longTitle + " is not higher than " + shortTitle, longTitle.height > shortTitle.height);
        assertTrue(longTitle + " is too wide", longTitle.width < shortTitle.width * 1.3);
    }

    private Schema devices(Point... places) {
        appSettings.setUseSchemaGrid(true);
        appSettings.setSchemaGridGap(20);
        List<PluginConfig> devices = new ArrayList<>();
        for (Point place : places) {
            String id = "device" + devices.size();
            devices.add(PluginConfig.create(
                    id, PluginDescriptor.Type.DEVICE, id, "tape.jar", SchemaPoint.of(place.x, place.y), Config.inMemory()
            ));
        }
        config.setDevices(devices);
        Schema schema = schema();
        measure(schema);
        return schema;
    }

    private static void measure(Schema schema) {
        Graphics2D graphics = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
        schema.measure(graphics);
        graphics.dispose();
    }

    private static Point location(Element element) {
        return new Point(element.getX(), element.getY());
    }
}
