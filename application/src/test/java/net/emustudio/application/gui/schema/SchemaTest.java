/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import net.emustudio.application.gui.components.P;
import net.emustudio.application.gui.schema.elements.ConnectionLine;
import net.emustudio.application.gui.schema.elements.Element;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.*;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static net.emustudio.application.gui.schema.SchemaTestSupport.mouseEvent;
import static org.junit.Assert.*;

public class SchemaTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void resizingAComponentSurvivesRepaintAndReopening() throws Exception {
        AppSettings settings = SchemaTestSupport.createAppSettings(false, 10);
        Rectangle resized;
        Path path = temporaryFolder.getRoot().toPath().resolve("schema-resize.toml");
        Graphics2D graphics = SchemaTestSupport.createGraphics();
        try {
            try (ComputerConfig config = ComputerConfig.create("Schema resize", path)) {
                Schema schema = new Schema(config, settings);
                schema.placePlugin(PLUGIN_TYPE.DEVICE, "ibm-xt-board.jar", new Point(200, 200));
                DrawingPanel panel = new DrawingPanel(schema);
                Element device = schema.getAllElements().get(0);
                panel.paintComponent(graphics);

                Rectangle original = device.getRectangle();
                int right = original.x + original.width;
                int middle = device.getY();
                panel.mousePressed(mouseEvent(panel, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1, right - 2, middle));
                panel.mouseDragged(mouseEvent(panel, MouseEvent.MOUSE_DRAGGED, MouseEvent.NOBUTTON, right + 38, middle));
                panel.paintComponent(graphics);
                panel.mouseReleased(mouseEvent(panel, MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON1, right + 38, middle));

                resized = new Rectangle(original.x, original.y, original.width + 40, original.height);
                assertEquals(resized, device.getRectangle());
                schema.save();
            }
            try (ComputerConfig config = ComputerConfig.load(path)) {
                Schema reopened = new Schema(config, settings);
                reopened.measure(graphics);
                assertEquals(resized, reopened.getAllElements().get(0).getRectangle());
            }
        } finally {
            graphics.dispose();
        }
    }

    @Test
    public void resizingPushesBlockingChainAndSavesTheNewPositions() throws Exception {
        AppSettings settings = SchemaTestSupport.createAppSettings(true, 10);
        Path path = temporaryFolder.getRoot().toPath().resolve("schema-push.toml");
        Graphics2D graphics = SchemaTestSupport.createGraphics();
        try {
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
                panel.paintComponent(graphics);

                Rectangle original = resized.getRectangle();
                Rectangle clearBounds = clear.getRectangle();
                int right = original.x + original.width;
                int y = resized.getY();
                panel.mousePressed(mouseEvent(panel, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1, right, y));
                panel.mouseDragged(mouseEvent(panel, MouseEvent.MOUSE_DRAGGED, MouseEvent.NOBUTTON, right + 310, y));
                panel.mouseReleased(mouseEvent(panel, MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON1, right + 310, y));
                panel.paintComponent(graphics);

                assertEquals(new Rectangle(original.x, original.y, original.width + 310, original.height),
                        resized.getRectangle());
                assertTrue(first.getRectangle().x >= right + 310);
                assertTrue(middle.getRectangle().x >= first.getRectangle().getMaxX());
                assertTrue(last.getRectangle().x >= middle.getRectangle().getMaxX());
                assertEquals(List.of(240, 280, 280), List.of(first.getY(), middle.getY(), last.getY()));
                for (Element blocker : List.of(first, middle, last)) {
                    assertEquals(0, blocker.getX() % 10);
                }
                assertEquals(clearBounds, clear.getRectangle());
                pushedLayout = List.of(resized.getRectangle(), last.getRectangle(), middle.getRectangle(),
                        first.getRectangle(), clear.getRectangle());
                schema.save();
            }
            try (ComputerConfig config = ComputerConfig.load(path)) {
                Schema reopened = new Schema(config, settings);
                reopened.measure(graphics);
                assertEquals(pushedLayout, reopened.getAllElements().stream().map(Element::getRectangle)
                        .collect(Collectors.toList()));
                assertEquals(1, reopened.getConnectionLines().size());
            }
        } finally {
            graphics.dispose();
        }
    }

    @Test
    public void resizingKeepsFollowingTheDragWhenPushedNodesExpandTheTopOfTheCanvas() throws Exception {
        try (ComputerConfig config = SchemaTestSupport.createComputerConfig(temporaryFolder, "push-up")) {
            Schema schema = new Schema(config, SchemaTestSupport.createAppSettings(false, 10));
            Element resized = schema.placePlugin(PLUGIN_TYPE.DEVICE, "resized.jar", new Point(200, 160));
            Element first = schema.placePlugin(PLUGIN_TYPE.DEVICE, "first.jar", new Point(200, 90));
            Element last = schema.placePlugin(PLUGIN_TYPE.DEVICE, "last.jar", new Point(200, 27));
            DrawingPanel panel = new DrawingPanel(schema);
            Graphics2D graphics = SchemaTestSupport.createGraphics();
            try {
                panel.paintComponent(graphics);
                Rectangle original = resized.getRectangle();
                int x = resized.getX();
                int y = original.y;
                panel.mousePressed(mouseEvent(panel, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1, x, y));
                panel.mouseDragged(mouseEvent(panel, MouseEvent.MOUSE_DRAGGED, MouseEvent.NOBUTTON, x, y - 30));
                assertTrue(last.getRectangle().y < 0);

                panel.mouseDragged(mouseEvent(panel, MouseEvent.MOUSE_DRAGGED, MouseEvent.NOBUTTON, x, y - 40));
                panel.mouseReleased(mouseEvent(panel, MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON1, x, y - 40));

                assertEquals(new Rectangle(original.x, y - 40, original.width, original.height + 40),
                        resized.getRectangle());
                assertTrue(first.getRectangle().getMaxY() <= resized.getRectangle().y);
                assertTrue(last.getRectangle().getMaxY() <= first.getRectangle().y);
                assertTrue(panel.viewBounds(last.getRectangle()).y >= 0);
            } finally {
                graphics.dispose();
            }
        }
    }

    @Test
    public void savePersistsElementsConnectionsAndGridSnapping() throws Exception {
        try (ComputerConfig config = SchemaTestSupport.createComputerConfig(temporaryFolder, "schema-save")) {
            AppSettings appSettings = SchemaTestSupport.createAppSettings(true, 10);
            Schema schema = new Schema(config, appSettings);

            schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(13, 17));
            schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(56, 14));
            schema.placePlugin(PLUGIN_TYPE.MEMORY, "memory.jar", new Point(84, 39));
            schema.placePlugin(PLUGIN_TYPE.DEVICE, "device.jar", new Point(117, 84));

            Element compiler = findElement(schema.getAllElements(), PLUGIN_TYPE.COMPILER);
            Element cpu = findElement(schema.getAllElements(), PLUGIN_TYPE.CPU);
            schema.addConnectionLine(compiler, cpu, List.of(P.of(33, 44)), true);
            schema.save();

            PluginConfig compilerConfig = config.getCompiler().get();
            PluginConfig cpuConfig = config.getCPU().get();
            PluginConfig memoryConfig = config.getMemory().get();
            PluginConfig deviceConfig = config.getDevices().get(0);
            PluginConnection connection = config.getConnections().get(0);

            assertEquals(SchemaPoint.of(10, 20), compilerConfig.getSchemaPoint());
            assertEquals(SchemaPoint.of(60, 10), cpuConfig.getSchemaPoint());
            assertEquals(SchemaPoint.of(80, 40), memoryConfig.getSchemaPoint());
            assertEquals(SchemaPoint.of(120, 80), deviceConfig.getSchemaPoint());
            assertEquals(List.of(SchemaPoint.of(30, 40)), connection.getSchemaPoints());
        }
    }

    @Test
    public void selectAllAndDeleteSelectedRemovesAllElementsAndConnections() throws Exception {
        try (ComputerConfig config = SchemaTestSupport.createComputerConfig(temporaryFolder, "schema-delete")) {
            Schema schema = new Schema(config, SchemaTestSupport.createAppSettings(true, 10));

            schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(10, 10));
            schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(100, 10));
            Element compiler = findElement(schema.getAllElements(), PLUGIN_TYPE.COMPILER);
            Element cpu = findElement(schema.getAllElements(), PLUGIN_TYPE.CPU);
            schema.addConnectionLine(compiler, cpu, List.of(P.of(50, 10)), true);

            schema.selectAll();
            schema.deleteSelected();

            assertTrue(schema.getAllElements().isEmpty());
            assertTrue(schema.getConnectionLines().isEmpty());
        }
    }

    @Test
    public void crossingLookupMovementAndLineLookupUseSchemaGeometry() throws Exception {
        try (ComputerConfig config = SchemaTestSupport.createComputerConfig(temporaryFolder, "schema-geometry")) {
            Schema schema = new Schema(config, SchemaTestSupport.createAppSettings(true, 10));

            schema.placePlugin(PLUGIN_TYPE.DEVICE, "device.jar", new Point(82, 82));
            Element device = findElement(schema.getAllElements(), PLUGIN_TYPE.DEVICE);
            Graphics2D graphics = SchemaTestSupport.createGraphics();
            try {
                device.measure(graphics);
            } finally {
                graphics.dispose();
            }
            assertSame(device, schema.getCrossingElement(new Point(device.getX(), device.getY())));

            device.setSelected(true);
            schema.moveSelection(8, 17);
            assertEquals(90, device.getX());
            assertEquals(100, device.getY());

            schema.moveElement(device, new Point(0, 0));
            assertPoint(device.getSchemaPoint(), 0, 0);

            schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(100, 200));
            schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(320, 200));
            Element compiler = findElement(schema.getAllElements(), PLUGIN_TYPE.COMPILER);
            Element cpu = findElement(schema.getAllElements(), PLUGIN_TYPE.CPU);
            schema.addConnectionLine(compiler, cpu, List.of(P.of(210, 200)), false);

            List<ConnectionLine> lines = schema.getConnectionLines();
            assertTrue(schema.isConnected(compiler, cpu));
            assertSame(lines.get(0), schema.findCrossingLine(new Point(210, 200)));
        }
    }

    @Test
    public void hitTestingChoosesTheCloserOfNearbyRoutes() throws Exception {
        try (ComputerConfig config = SchemaTestSupport.createComputerConfig(temporaryFolder, "nearby routes")) {
            Schema schema = new Schema(config, SchemaTestSupport.createAppSettings(false, 10));
            schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(100, 100));
            schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(320, 100));
            schema.placePlugin(PLUGIN_TYPE.DEVICE, "device.jar", new Point(320, 220));
            List<Element> nodes = schema.getAllElements();
            schema.addConnectionLine(nodes.get(0), nodes.get(1), List.of(), true);
            schema.addConnectionLine(nodes.get(0), nodes.get(2),
                    List.of(P.of(200, 105), P.of(230, 105), P.of(230, 220)), true);

            assertSame(schema.getConnectionLines().get(0), schema.findCrossingLine(new Point(215, 101)));
            assertSame(schema.getConnectionLines().get(1), schema.findCrossingLine(new Point(215, 104)));
        }
    }

    @Test
    public void loadRestoresConfiguredElementsAndSkipsConnectionsToMissingPlugins() throws Exception {
        try (ComputerConfig config = SchemaTestSupport.createComputerConfig(temporaryFolder, "schema-load")) {
            config.setCompiler(SchemaTestSupport.pluginConfig("compiler-id", PLUGIN_TYPE.COMPILER, "compiler.jar", 13, 17));
            config.setCPU(SchemaTestSupport.pluginConfig("cpu-id", PLUGIN_TYPE.CPU, "cpu.jar", 56, 14));
            config.setMemory(SchemaTestSupport.pluginConfig("memory-id", PLUGIN_TYPE.MEMORY, "memory.jar", 84, 39));
            config.setDevices(List.of(
                    SchemaTestSupport.pluginConfig("device-id", PLUGIN_TYPE.DEVICE, "device.jar", 117, 84)
            ));
            config.setConnections(Arrays.asList(
                    PluginConnection.create("compiler-id", "cpu-id", true, List.of(SchemaPoint.of(23, 27))),
                    PluginConnection.create("compiler-id", "missing-id", false, List.of(SchemaPoint.of(99, 99)))
            ));

            Schema schema = new Schema(config, SchemaTestSupport.createAppSettings(true, 10));

            Element compiler = findElement(schema.getAllElements(), PLUGIN_TYPE.COMPILER);
            Element cpu = findElement(schema.getAllElements(), PLUGIN_TYPE.CPU);
            Element memory = findElement(schema.getAllElements(), PLUGIN_TYPE.MEMORY);
            Element device = findElement(schema.getAllElements(), PLUGIN_TYPE.DEVICE);

            assertEquals(4, schema.getAllElements().size());
            assertPoint(compiler.getSchemaPoint(), 13, 17);
            assertPoint(cpu.getSchemaPoint(), 56, 14);
            assertPoint(memory.getSchemaPoint(), 84, 39);
            assertPoint(device.getSchemaPoint(), 117, 84);
            assertEquals(1, schema.getConnectionLines().size());
            assertTrue(schema.isConnected(compiler, cpu));
            assertFalse(schema.isConnected(compiler, memory));
            assertEquals(SchemaPoint.of(23, 27), schema.getConnectionLines().get(0).toPluginConnection().getSchemaPoints().get(0));
        }
    }

    @Test
    public void selectionBorderLookupAndLineEditingUseMeasuredGeometryAndGrid() throws Exception {
        try (ComputerConfig config = SchemaTestSupport.createComputerConfig(temporaryFolder, "schema-selection")) {
            Schema schema = new Schema(config, SchemaTestSupport.createAppSettings(true, 10));

            schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(100, 80));
            schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(320, 80));
            Element compiler = findElement(schema.getAllElements(), PLUGIN_TYPE.COMPILER);
            Element cpu = findElement(schema.getAllElements(), PLUGIN_TYPE.CPU);
            measureAllElements(schema);

            schema.addConnectionLine(compiler, cpu, List.of(P.of(210, 80)), false);
            ConnectionLine line = schema.getConnectionLines().get(0);

            schema.select(0, 0, 80, 80);
            assertTrue(compiler.isSelected());
            assertFalse(cpu.isSelected());

            schema.deselectAll();
            schema.select(205, 75, 10, 10);
            assertTrue(line.isSelected());
            assertFalse(compiler.isSelected());

            Rectangle bounds = compiler.getRectangle();
            assertSame(compiler, schema.getElementByBorderPoint(new Point(bounds.x, compiler.getY())));
            assertNull(schema.getElementByBorderPoint(new Point(250, 250)));
            assertNull(schema.getCrossingElement(null));

            P linePoint = line.getPoints().get(0);
            schema.moveLinePoint(line, linePoint, new Point(215, 95));
            assertPoint(linePoint, 220, 100);

            schema.moveLinePoint(line, linePoint, new Point(cpu.getX(), cpu.getY()));
            assertPoint(linePoint, 220, 100);

            schema.moveLinePoint(line, linePoint, new Point(0, 0));
            assertPoint(linePoint, 220, 100);

            schema.addLinePoint(line, 0, new Point(187, 63));
            assertEquals(2, line.getPoints().size());
            assertPoint(line.getPoints().get(0), 190, 60);

            schema.removeConnectionLine(line);
            assertTrue(schema.getConnectionLines().isEmpty());
        }
    }

    @Test
    public void moveSelectionMovesSelectedLinePointsAndDeleteSelectedRemovesOnlySelectedLines() throws Exception {
        try (ComputerConfig config = SchemaTestSupport.createComputerConfig(temporaryFolder, "schema-line-move")) {
            Schema schema = new Schema(config, SchemaTestSupport.createAppSettings(true, 10));

            schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(100, 80));
            schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(320, 80));
            Element compiler = findElement(schema.getAllElements(), PLUGIN_TYPE.COMPILER);
            Element cpu = findElement(schema.getAllElements(), PLUGIN_TYPE.CPU);
            schema.addConnectionLine(compiler, cpu, List.of(P.of(210, 80)), false);

            ConnectionLine line = schema.getConnectionLines().get(0);
            P point = line.getPoints().get(0);
            line.setSelected(true);

            schema.moveSelection(15, 15);

            assertPoint(point, 230, 100);
            assertEquals(2, schema.getAllElements().size());

            schema.deleteSelected();

            assertEquals(2, schema.getAllElements().size());
            assertTrue(schema.getConnectionLines().isEmpty());
        }
    }

    @Test
    public void replacingAndRemovingElementsUpdatesIncidentLinesAndClearsSavedConfig() throws Exception {
        try (ComputerConfig config = SchemaTestSupport.createComputerConfig(temporaryFolder, "schema-replace")) {
            Schema schema = new Schema(config, SchemaTestSupport.createAppSettings(true, 10));

            schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(20, 20));
            schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(120, 20));
            schema.placePlugin(PLUGIN_TYPE.MEMORY, "memory.jar", new Point(220, 20));
            schema.placePlugin(PLUGIN_TYPE.DEVICE, "device.jar", new Point(320, 20));

            Element compiler = findElement(schema.getAllElements(), PLUGIN_TYPE.COMPILER);
            Element cpu = findElement(schema.getAllElements(), PLUGIN_TYPE.CPU);
            Element memory = findElement(schema.getAllElements(), PLUGIN_TYPE.MEMORY);
            Element device = findElement(schema.getAllElements(), PLUGIN_TYPE.DEVICE);

            schema.addConnectionLine(compiler, cpu, List.of(P.of(70, 20)), true);
            schema.addConnectionLine(cpu, memory, List.of(P.of(170, 20)), false);

            schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler-v2.jar", new Point(30, 30));
            Element newCompiler = findElement(schema.getAllElements(), PLUGIN_TYPE.COMPILER);
            assertNotSame(compiler, newCompiler);
            assertTrue(schema.isConnected(newCompiler, cpu));
            assertFalse(schema.isConnected(compiler, cpu));

            schema.placePlugin(PLUGIN_TYPE.CPU, "cpu-v2.jar", new Point(130, 30));
            Element newCpu = findElement(schema.getAllElements(), PLUGIN_TYPE.CPU);
            assertNotSame(cpu, newCpu);
            assertTrue(schema.isConnected(newCompiler, newCpu));
            assertTrue(schema.isConnected(newCpu, memory));
            assertFalse(schema.isConnected(newCompiler, cpu));
            assertFalse(schema.isConnected(cpu, memory));

            schema.placePlugin(PLUGIN_TYPE.MEMORY, "memory-v2.jar", new Point(230, 30));
            Element newMemory = findElement(schema.getAllElements(), PLUGIN_TYPE.MEMORY);
            assertNotSame(memory, newMemory);
            assertTrue(schema.isConnected(newCpu, newMemory));
            assertFalse(schema.isConnected(newCpu, memory));

            schema.removeElement(newCompiler);
            assertEquals(3, schema.getAllElements().size());
            assertEquals(1, schema.getConnectionLines().size());
            assertFalse(schema.getAllElements().stream().anyMatch(element -> element.getPluginType() == PLUGIN_TYPE.COMPILER));

            schema.removeElement(newCpu);
            assertEquals(2, schema.getAllElements().size());
            assertTrue(schema.getConnectionLines().isEmpty());
            assertFalse(schema.getAllElements().stream().anyMatch(element -> element.getPluginType() == PLUGIN_TYPE.CPU));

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
    public void disablingGridLeavesNewElementCoordinatesUntouched() throws Exception {
        try (ComputerConfig config = SchemaTestSupport.createComputerConfig(temporaryFolder, "schema-grid")) {
            Schema schema = new Schema(config, SchemaTestSupport.createAppSettings(true, 10));

            schema.setUseSchemaGrid(false);
            schema.placePlugin(PLUGIN_TYPE.DEVICE, "device.jar", new Point(117, 84));

            assertFalse(schema.useSchemaGrid());
            assertPoint(findElement(schema.getAllElements(), PLUGIN_TYPE.DEVICE).getSchemaPoint(), 117, 84);
        }
    }

    @Test
    public void moveElementHonorsGridGapAndMovesAcrossLinePoints() throws Exception {
        try (ComputerConfig config = SchemaTestSupport.createComputerConfig(temporaryFolder, "schema-move-element")) {
            Schema schema = new Schema(config, SchemaTestSupport.createAppSettings(true, 10));

            assertSame(config, schema.getComputerConfig());
            schema.setSchemaGridGap(5);
            assertEquals(5, schema.getSchemaGridGap());

            schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(30, 30));
            schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(150, 30));
            schema.placePlugin(PLUGIN_TYPE.DEVICE, "device.jar", new Point(90, 100));

            Element compiler = findElement(schema.getAllElements(), PLUGIN_TYPE.COMPILER);
            Element cpu = findElement(schema.getAllElements(), PLUGIN_TYPE.CPU);
            Element device = findElement(schema.getAllElements(), PLUGIN_TYPE.DEVICE);
            measureAllElements(schema);

            schema.addConnectionLine(compiler, cpu, List.of(P.of(90, 30)), false);

            schema.moveElement(device, new Point(90, 30));
            assertPoint(device.getSchemaPoint(), 90, 30);
            assertPoint(schema.getConnectionLines().get(0).getPoints().get(0), 90, 30);

            schema.moveElement(device, new Point(242, 93));
            assertPoint(device.getSchemaPoint(), 240, 95);
        }
    }

    @Test
    public void draggingSelectionPushesBlockersAndKeepsFollowingThePointer() throws Exception {
        try (ComputerConfig config = SchemaTestSupport.createComputerConfig(temporaryFolder, "drag-chain")) {
            Schema schema = new Schema(config, SchemaTestSupport.createAppSettings(true, 10));
            Element dragged = schema.placePlugin(PLUGIN_TYPE.DEVICE, "dragged.jar", new Point(200, 300));
            Element selected = schema.placePlugin(PLUGIN_TYPE.DEVICE, "selected.jar", new Point(400, 300));
            Element last = schema.placePlugin(PLUGIN_TYPE.DEVICE, "last.jar", new Point(200, 50));
            Element first = schema.placePlugin(PLUGIN_TYPE.DEVICE, "first.jar", new Point(200, 180));
            Element clear = schema.placePlugin(PLUGIN_TYPE.DEVICE, "clear.jar", new Point(600, 180));
            schema.addConnectionLine(dragged, first, List.of(), true);
            dragged.setSelected(true);
            selected.setSelected(true);
            DrawingPanel panel = new DrawingPanel(schema);
            measureAllElements(schema);

            panel.mousePressed(mouseEvent(panel, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1, 200, 300));
            panel.mouseDragged(mouseEvent(panel, MouseEvent.MOUSE_DRAGGED, MouseEvent.NOBUTTON, 200, 100));
            assertTrue(last.getRectangle().y < 0);
            panel.mouseDragged(mouseEvent(panel, MouseEvent.MOUSE_DRAGGED, MouseEvent.NOBUTTON, 200, -10));
            panel.mouseReleased(mouseEvent(panel, MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON1, 200, -10));

            assertPoint(dragged.getSchemaPoint(), 200, -10);
            assertPoint(selected.getSchemaPoint(), 400, -10);
            assertTrue(first.getRectangle().getMaxY() <= dragged.getRectangle().y);
            assertTrue(last.getRectangle().getMaxY() <= first.getRectangle().y);
            assertTrue(panel.viewBounds(last.getRectangle()).y >= 0);
            assertEquals(0, first.getY() % 10);
            assertEquals(0, last.getY() % 10);
            assertPoint(clear.getSchemaPoint(), 600, 180);
            assertTrue(schema.isConnected(dragged, first));
        }
    }

    @Test
    public void diagonalMovePushesNodesAlongItsPath() throws Exception {
        try (ComputerConfig config = SchemaTestSupport.createComputerConfig(temporaryFolder, "drag-diagonal")) {
            Schema schema = new Schema(config, SchemaTestSupport.createAppSettings(false, 10));
            Element dragged = schema.placePlugin(PLUGIN_TYPE.DEVICE, "dragged.jar", new Point(100, 100));
            Element crossed = schema.placePlugin(PLUGIN_TYPE.DEVICE, "crossed.jar", new Point(400, 300));
            Element clear = schema.placePlugin(PLUGIN_TYPE.DEVICE, "clear.jar", new Point(400, 130));
            measureAllElements(schema);

            schema.moveElement(dragged, new Point(700, 500));

            assertPoint(dragged.getSchemaPoint(), 700, 500);
            assertTrue(crossed.getRectangle().x >= dragged.getRectangle().getMaxX());
            assertEquals(300, crossed.getY());
            assertPoint(clear.getSchemaPoint(), 400, 130);
        }
    }

    private Element findElement(List<Element> elements, PLUGIN_TYPE type) {
        for (Element element : elements) {
            if (element.getPluginType() == type) {
                return element;
            }
        }
        throw new AssertionError("Missing element of type " + type);
    }

    private void measureAllElements(Schema schema) {
        Graphics2D graphics = SchemaTestSupport.createGraphics();
        try {
            for (Element element : schema.getAllElements()) {
                element.measure(graphics);
            }
        } finally {
            graphics.dispose();
        }
    }

    private void assertPoint(P point, int x, int y) {
        assertEquals(x, point.ix());
        assertEquals(y, point.iy());
    }
}
