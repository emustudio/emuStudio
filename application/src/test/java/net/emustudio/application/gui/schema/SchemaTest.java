/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.*;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static net.emustudio.application.gui.schema.SchemaTestSupport.*;
import static org.junit.Assert.*;

public class SchemaTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void resizedElementSurvivesRepaintAndReopening() throws Exception {
        AppSettings settings = createAppSettings(false, 10);
        Path path = temporaryFolder.getRoot().toPath().resolve("schema-resize.toml");
        Rectangle resized;
        try (ComputerConfig config = ComputerConfig.create("Schema resize", path)) {
            Schema schema = new Schema(config, settings);
            Element device = schema.placePlugin(PLUGIN_TYPE.DEVICE, "ibm-xt-board.jar", new Point(200, 200));
            DrawingPanel panel = new DrawingPanel(schema);
            paint(panel);
            Rectangle original = device.getRectangle();
            int right = original.x + original.width;

            press(panel, right - 2, device.getY());
            dragTo(panel, right + 38, device.getY());
            paint(panel);
            release(panel, right + 38, device.getY());
            schema.save();

            resized = new Rectangle(original.x, original.y, original.width + 40, original.height);
            assertEquals(resized, device.getRectangle());
        }

        try (ComputerConfig config = ComputerConfig.load(path)) {
            Schema reopened = new Schema(config, settings);
            measure(reopened);
            assertEquals(resized, reopened.getAllElements().get(0).getRectangle());
        }
    }

    @Test
    public void resizingPushesBlockingChainAndSavesNewPositions() throws Exception {
        AppSettings settings = createAppSettings(true, 10);
        Path path = temporaryFolder.getRoot().toPath().resolve("schema-push.toml");
        List<Rectangle> pushedLayout;
        try (ComputerConfig config = ComputerConfig.create("Push chain", path)) {
            Schema schema = new Schema(config, settings);
            Element resized = schema.placePlugin(PLUGIN_TYPE.DEVICE, "resized.jar", new Point(200, 200));
            Element last = schema.placePlugin(PLUGIN_TYPE.DEVICE, "last.jar", new Point(680, 280));
            Element middle = schema.placePlugin(PLUGIN_TYPE.DEVICE, "middle.jar", new Point(520, 280));
            Element first = schema.placePlugin(PLUGIN_TYPE.DEVICE, "first.jar", new Point(360, 240));
            Element clear = schema.placePlugin(PLUGIN_TYPE.DEVICE, "clear.jar", new Point(360, 380));
            schema.addConnectionLine(resized, first, List.of(), true);
            DrawingPanel panel = new DrawingPanel(schema);
            paint(panel);
            Rectangle original = resized.getRectangle();
            Rectangle clearBounds = clear.getRectangle();
            int right = original.x + original.width;

            dragAndDrop(panel, right, resized.getY(), right + 310, resized.getY());
            paint(panel);
            schema.save();

            assertEquals(new Rectangle(original.x, original.y, original.width + 310, original.height),
                    resized.getRectangle());
            assertTrue(first.getRectangle().x >= right + 310);
            assertTrue(middle.getRectangle().x >= first.getRectangle().getMaxX());
            assertTrue(last.getRectangle().x >= middle.getRectangle().getMaxX());
            assertEquals(List.of(240, 280, 280), List.of(first.getY(), middle.getY(), last.getY()));
            assertEquals(List.of(0, 0, 0), List.of(first.getX() % 10, middle.getX() % 10, last.getX() % 10));
            assertEquals(clearBounds, clear.getRectangle());
            pushedLayout = rectangles(schema);
        }

        try (ComputerConfig config = ComputerConfig.load(path)) {
            Schema reopened = new Schema(config, settings);
            measure(reopened);
            assertEquals(pushedLayout, rectangles(reopened));
            assertEquals(1, reopened.getConnectionLines().size());
        }
    }

    @Test
    public void resizingKeepsFollowingDragWhenPushedElementsExpandCanvasTop() throws Exception {
        try (ComputerConfig config = createComputerConfig(temporaryFolder, "push-up")) {
            Schema schema = new Schema(config, createAppSettings(false, 10));
            Element resized = schema.placePlugin(PLUGIN_TYPE.DEVICE, "resized.jar", new Point(200, 160));
            Element first = schema.placePlugin(PLUGIN_TYPE.DEVICE, "first.jar", new Point(200, 90));
            Element last = schema.placePlugin(PLUGIN_TYPE.DEVICE, "last.jar", new Point(200, 27));
            DrawingPanel panel = new DrawingPanel(schema);
            paint(panel);
            Rectangle original = resized.getRectangle();
            int x = resized.getX();
            int y = original.y;

            press(panel, x, y);
            dragTo(panel, x, y - 30);
            assertTrue(last.getRectangle().y < 0);
            dragTo(panel, x, y - 40);
            release(panel, x, y - 40);

            assertEquals(new Rectangle(original.x, y - 40, original.width, original.height + 40),
                    resized.getRectangle());
            assertTrue(first.getRectangle().getMaxY() <= resized.getRectangle().y);
            assertTrue(last.getRectangle().getMaxY() <= first.getRectangle().y);
            assertTrue(panel.viewBounds(last.getRectangle()).y >= 0);
        }
    }

    @Test
    public void gridSnapsPlacedElementsAndSavedWaypointsUnlessDisabled() throws Exception {
        try (ComputerConfig config = createComputerConfig(temporaryFolder, "schema-save")) {
            Schema schema = new Schema(config, createAppSettings(true, 10));
            Element compiler = schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(13, 17));
            Element cpu = schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(56, 14));
            schema.placePlugin(PLUGIN_TYPE.MEMORY, "memory.jar", new Point(84, 39));
            schema.placePlugin(PLUGIN_TYPE.DEVICE, "device.jar", new Point(117, 84));
            schema.addConnectionLine(compiler, cpu, List.of(P.of(33, 44)), true);

            schema.save();

            assertEquals(SchemaPoint.of(10, 20), config.getCompiler().get().getSchemaPoint());
            assertEquals(SchemaPoint.of(60, 10), config.getCPU().get().getSchemaPoint());
            assertEquals(SchemaPoint.of(80, 40), config.getMemory().get().getSchemaPoint());
            assertEquals(SchemaPoint.of(120, 80), config.getDevices().get(0).getSchemaPoint());
            assertEquals(List.of(SchemaPoint.of(30, 40)), config.getConnections().get(0).getSchemaPoints());

            schema.setUseSchemaGrid(false);
            Element unsnapped = schema.placePlugin(PLUGIN_TYPE.DEVICE, "device.jar", new Point(117, 84));
            assertFalse(schema.useSchemaGrid());
            assertEquals(new Point(117, 84), location(unsnapped.getSchemaPoint()));
        }
    }

    @Test
    public void deleteSelectedRemovesOnlySelectionAfterMovingSelectedWaypoints() throws Exception {
        try (ComputerConfig config = createComputerConfig(temporaryFolder, "schema-delete")) {
            Schema schema = new Schema(config, createAppSettings(true, 10));
            Element compiler = schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(100, 80));
            Element cpu = schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(320, 80));
            schema.addConnectionLine(compiler, cpu, List.of(P.of(210, 80)), false);
            ConnectionLine line = schema.getConnectionLines().get(0);
            P waypoint = line.getPoints().get(0);
            line.setSelected(true);

            schema.moveSelection(15, 15);
            schema.deleteSelected();

            assertEquals(new Point(230, 100), location(waypoint));
            assertEquals(List.of(cpu, compiler), schema.getAllElements());
            assertTrue(schema.getConnectionLines().isEmpty());

            schema.addConnectionLine(compiler, cpu, List.of(), true);
            schema.selectAll();
            schema.deleteSelected();
            assertTrue(schema.getAllElements().isEmpty());
            assertTrue(schema.getConnectionLines().isEmpty());
        }
    }

    @Test
    public void crossingLookupAndMovementUseMeasuredGeometryAndGrid() throws Exception {
        try (ComputerConfig config = createComputerConfig(temporaryFolder, "schema-geometry")) {
            Schema schema = new Schema(config, createAppSettings(true, 10));
            Element device = schema.placePlugin(PLUGIN_TYPE.DEVICE, "device.jar", new Point(82, 82));
            Element compiler = schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(100, 200));
            Element cpu = schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(320, 200));
            schema.addConnectionLine(compiler, cpu, List.of(P.of(210, 200)), false);
            measure(schema);
            assertSame(device, schema.getCrossingElement(new Point(device.getX(), device.getY())));
            assertNull(schema.getCrossingElement(null));
            assertSame(schema.getConnectionLines().get(0), schema.findCrossingLine(new Point(210, 200)));

            device.setSelected(true);
            schema.moveSelection(8, 17);
            assertEquals(new Point(90, 100), location(device.getSchemaPoint()));

            schema.moveElement(device, new Point(0, 0));
            assertEquals(new Point(0, 0), location(device.getSchemaPoint()));
        }
    }

    @Test
    public void hitTestingChoosesCloserOfNearbyRoutes() throws Exception {
        try (ComputerConfig config = createComputerConfig(temporaryFolder, "nearby routes")) {
            Schema schema = new Schema(config, createAppSettings(false, 10));
            Element cpu = schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(100, 100));
            Element compiler = schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(320, 100));
            Element device = schema.placePlugin(PLUGIN_TYPE.DEVICE, "device.jar", new Point(320, 220));
            schema.addConnectionLine(cpu, compiler, List.of(), true);
            schema.addConnectionLine(cpu, device, List.of(P.of(200, 105), P.of(230, 105), P.of(230, 220)), true);

            assertSame(schema.getConnectionLines().get(0), schema.findCrossingLine(new Point(215, 101)));
            assertSame(schema.getConnectionLines().get(1), schema.findCrossingLine(new Point(215, 104)));
        }
    }

    @Test
    public void loadRestoresConfiguredElementsAndSkipsConnectionsToMissingPlugins() throws Exception {
        try (ComputerConfig config = createComputerConfig(temporaryFolder, "schema-load")) {
            config.setCompiler(pluginConfig("compiler-id", PLUGIN_TYPE.COMPILER, "compiler.jar", 13, 17));
            config.setCPU(pluginConfig("cpu-id", PLUGIN_TYPE.CPU, "cpu.jar", 56, 14));
            config.setMemory(pluginConfig("memory-id", PLUGIN_TYPE.MEMORY, "memory.jar", 84, 39));
            config.setDevices(List.of(pluginConfig("device-id", PLUGIN_TYPE.DEVICE, "device.jar", 117, 84)));
            config.setConnections(List.of(
                    PluginConnection.create("compiler-id", "cpu-id", true, List.of(SchemaPoint.of(23, 27))),
                    PluginConnection.create("compiler-id", "missing-id", false, List.of(SchemaPoint.of(99, 99)))
            ));

            Schema schema = new Schema(config, createAppSettings(true, 10));

            assertEquals(List.of(new Point(56, 14), new Point(84, 39), new Point(13, 17), new Point(117, 84)),
                    schema.getAllElements().stream().map(element -> location(element.getSchemaPoint()))
                            .collect(Collectors.toList()));
            PluginConnection connection = schema.getConnections().get(0);
            assertEquals(1, schema.getConnections().size());
            assertEquals(List.of("compiler-id", "cpu-id"), List.of(connection.getFromPluginId(), connection.getToPluginId()));
            assertEquals(List.of(SchemaPoint.of(23, 27)), connection.getSchemaPoints());
        }
    }

    @Test
    public void selectionBorderLookupAndWaypointEditingRespectGridMarginsAndElements() throws Exception {
        try (ComputerConfig config = createComputerConfig(temporaryFolder, "schema-selection")) {
            Schema schema = new Schema(config, createAppSettings(true, 10));
            Element compiler = schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(100, 80));
            Element cpu = schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(320, 80));
            measure(schema);
            schema.addConnectionLine(compiler, cpu, List.of(P.of(210, 80)), false);
            ConnectionLine line = schema.getConnectionLines().get(0);
            P waypoint = line.getPoints().get(0);

            schema.select(0, 0, 80, 80);
            assertEquals(List.of(false, true, false), List.of(cpu.isSelected(), compiler.isSelected(), line.isSelected()));
            schema.select(205, 75, 10, 10);
            assertEquals(List.of(false, false, true), List.of(cpu.isSelected(), compiler.isSelected(), line.isSelected()));
            schema.deselectAll();
            assertFalse(line.isSelected());

            Rectangle bounds = compiler.getRectangle();
            assertSame(compiler, schema.getElementByBorderPoint(new Point(bounds.x, compiler.getY())));
            assertNull(schema.getElementByBorderPoint(new Point(250, 250)));

            schema.moveLinePoint(line, waypoint, new Point(215, 95));
            schema.moveLinePoint(line, waypoint, new Point(cpu.getX(), cpu.getY()));
            schema.moveLinePoint(line, waypoint, new Point(0, 0));
            assertEquals(new Point(220, 100), location(waypoint));

            schema.addLinePoint(line, 0, new Point(187, 63));
            assertEquals(List.of(new Point(190, 60), new Point(220, 100)),
                    line.getPoints().stream().map(SchemaTestSupport::location).collect(Collectors.toList()));
        }
    }

    @Test
    public void replacingAndRemovingElementsUpdatesIncidentLinesAndClearsSavedConfig() throws Exception {
        try (ComputerConfig config = createComputerConfig(temporaryFolder, "schema-replace")) {
            Schema schema = new Schema(config, createAppSettings(true, 10));
            Element compiler = schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(20, 20));
            Element cpu = schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(120, 20));
            Element memory = schema.placePlugin(PLUGIN_TYPE.MEMORY, "memory.jar", new Point(220, 20));
            Element device = schema.placePlugin(PLUGIN_TYPE.DEVICE, "device.jar", new Point(320, 20));
            schema.addConnectionLine(compiler, cpu, List.of(P.of(70, 20)), true);
            schema.addConnectionLine(cpu, memory, List.of(P.of(170, 20)), false);

            Element newCompiler = schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler-v2.jar", new Point(30, 30));
            Element newCpu = schema.placePlugin(PLUGIN_TYPE.CPU, "cpu-v2.jar", new Point(130, 30));
            Element newMemory = schema.placePlugin(PLUGIN_TYPE.MEMORY, "memory-v2.jar", new Point(230, 30));

            assertEquals(List.of(newCpu, newMemory, newCompiler, device), schema.getAllElements());
            assertTrue(schema.isConnected(newCompiler, newCpu));
            assertTrue(schema.isConnected(newCpu, newMemory));
            assertFalse(schema.isConnected(compiler, cpu) || schema.isConnected(cpu, memory));

            schema.removeElement(newCompiler);
            assertEquals(1, schema.getConnectionLines().size());
            schema.removeElement(newCpu);
            assertTrue(schema.getConnectionLines().isEmpty());
            schema.removeElement(newMemory);
            schema.removeElement(device);
            assertTrue(schema.getAllElements().isEmpty());

            schema.save();
            assertFalse(config.getCompiler().isPresent());
            assertFalse(config.getCPU().isPresent());
            assertFalse(config.getMemory().isPresent());
            assertTrue(config.getDevices().isEmpty());
            assertTrue(config.getConnections().isEmpty());
        }
    }

    @Test
    public void moveElementHonorsGridGapAndMovesAcrossWaypoints() throws Exception {
        try (ComputerConfig config = createComputerConfig(temporaryFolder, "schema-move-element")) {
            Schema schema = new Schema(config, createAppSettings(true, 10));
            schema.setSchemaGridGap(5);
            Element compiler = schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(30, 30));
            Element cpu = schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(150, 30));
            Element device = schema.placePlugin(PLUGIN_TYPE.DEVICE, "device.jar", new Point(90, 100));
            measure(schema);
            schema.addConnectionLine(compiler, cpu, List.of(P.of(90, 30)), false);

            schema.moveElement(device, new Point(90, 30));
            assertEquals(new Point(90, 30), location(device.getSchemaPoint()));
            assertEquals(new Point(90, 30), location(schema.getConnectionLines().get(0).getPoints().get(0)));

            schema.moveElement(device, new Point(242, 93));
            assertEquals(new Point(240, 95), location(device.getSchemaPoint()));
            assertEquals(5, schema.getSchemaGridGap());
        }
    }

    @Test
    public void draggingSelectionPushesBlockersAndKeepsFollowingPointer() throws Exception {
        try (ComputerConfig config = createComputerConfig(temporaryFolder, "drag-chain")) {
            Schema schema = new Schema(config, createAppSettings(true, 10));
            Element dragged = schema.placePlugin(PLUGIN_TYPE.DEVICE, "dragged.jar", new Point(200, 300));
            Element selected = schema.placePlugin(PLUGIN_TYPE.DEVICE, "selected.jar", new Point(400, 300));
            Element last = schema.placePlugin(PLUGIN_TYPE.DEVICE, "last.jar", new Point(200, 50));
            Element first = schema.placePlugin(PLUGIN_TYPE.DEVICE, "first.jar", new Point(200, 180));
            Element clear = schema.placePlugin(PLUGIN_TYPE.DEVICE, "clear.jar", new Point(600, 180));
            schema.addConnectionLine(dragged, first, List.of(), true);
            dragged.setSelected(true);
            selected.setSelected(true);
            DrawingPanel panel = new DrawingPanel(schema);
            measure(schema);

            press(panel, 200, 300);
            dragTo(panel, 200, 100);
            assertTrue(last.getRectangle().y < 0);
            dragTo(panel, 200, -10);
            release(panel, 200, -10);

            assertEquals(new Point(200, -10), location(dragged.getSchemaPoint()));
            assertEquals(new Point(400, -10), location(selected.getSchemaPoint()));
            assertTrue(first.getRectangle().getMaxY() <= dragged.getRectangle().y);
            assertTrue(last.getRectangle().getMaxY() <= first.getRectangle().y);
            assertTrue(panel.viewBounds(last.getRectangle()).y >= 0);
            assertEquals(List.of(0, 0), List.of(first.getY() % 10, last.getY() % 10));
            assertEquals(new Point(600, 180), location(clear.getSchemaPoint()));
            assertTrue(schema.isConnected(dragged, first));
        }
    }

    @Test
    public void diagonalMovePushesElementsAlongItsPath() throws Exception {
        try (ComputerConfig config = createComputerConfig(temporaryFolder, "drag-diagonal")) {
            Schema schema = new Schema(config, createAppSettings(false, 10));
            Element dragged = schema.placePlugin(PLUGIN_TYPE.DEVICE, "dragged.jar", new Point(100, 100));
            Element crossed = schema.placePlugin(PLUGIN_TYPE.DEVICE, "crossed.jar", new Point(400, 300));
            Element clear = schema.placePlugin(PLUGIN_TYPE.DEVICE, "clear.jar", new Point(400, 130));
            measure(schema);

            schema.moveElement(dragged, new Point(700, 500));

            assertEquals(new Point(700, 500), location(dragged.getSchemaPoint()));
            assertTrue(crossed.getRectangle().x >= dragged.getRectangle().getMaxX());
            assertEquals(300, crossed.getY());
            assertEquals(new Point(400, 130), location(clear.getSchemaPoint()));
        }
    }

    private static List<Rectangle> rectangles(Schema schema) {
        return schema.getAllElements().stream().map(Element::getRectangle).collect(Collectors.toList());
    }
}
