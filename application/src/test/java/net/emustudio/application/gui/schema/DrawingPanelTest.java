/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static net.emustudio.application.gui.schema.SchemaTestSupport.*;
import static org.junit.Assert.*;

public class DrawingPanelTest {
    private static final int BACKGROUND = 0xffffffff;
    private static final int GRID = 0xffdddddd;
    private static final int SELECTION = 0xff2158c9;
    private static final int LABEL = 0xff000000;

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final AtomicInteger toolUses = new AtomicInteger();
    private ComputerConfig config;
    private Schema schema;
    private Element compiler;
    private Element cpu;
    private DrawingPanel panel;

    @Before
    public void setUp() throws Exception {
        config = createComputerConfig(temporaryFolder, "drawing panel");
        schema = new Schema(config, createAppSettings(false, 10));
        compiler = schema.placePlugin(PLUGIN_TYPE.COMPILER, "compiler.jar", new Point(100, 100));
        cpu = schema.placePlugin(PLUGIN_TYPE.CPU, "cpu.jar", new Point(400, 100));
        measure(schema);
        panel = new DrawingPanel(schema);
        panel.addToolListener(toolUses::incrementAndGet);
    }

    @After
    public void tearDown() {
        config.close();
    }

    @Test
    public void connectionToolSketchesAndConnectsElementsThroughCanvasWaypoint() {
        panel.setTool(DrawingPanel.Tool.TOOL_CONNECTION);
        panel.setFutureLineDirection(false);
        click(panel, 100, 100);
        assertEquals(BACKGROUND, paint(panel).getRGB(250, 100));

        moveTo(panel, 300, 100);
        assertNotEquals(BACKGROUND, paint(panel).getRGB(250, 100));

        dragAndDrop(panel, 250, 180, 250, 200);
        click(panel, 400, 100);

        ConnectionLine line = onlyLine();
        assertSame(compiler, line.from());
        assertSame(cpu, line.to());
        assertFalse(line.isBidirectional());
        assertEquals(List.of(new Point(250, 200)), waypoints(line));
        assertEquals(1, toolUses.get());
    }

    @Test
    public void connectionToolEndsWithoutNewLineFromEmptyCanvasDuplicateOrSelfConnection() {
        schema.addConnectionLine(compiler, cpu, List.of(), true);

        panel.setTool(DrawingPanel.Tool.TOOL_CONNECTION);
        click(panel, 250, 300);
        panel.setTool(DrawingPanel.Tool.TOOL_CONNECTION);
        click(panel, 100, 100);
        click(panel, 400, 100);
        panel.setTool(DrawingPanel.Tool.TOOL_CONNECTION);
        click(panel, 100, 100);
        click(panel, 100, 100);

        assertEquals(1, schema.getConnectionLines().size());
        assertEquals(3, toolUses.get());
    }

    @Test
    public void connectionRestartsAfterRightClickOrReleaseOverAnotherElement() {
        panel.setTool(DrawingPanel.Tool.TOOL_CONNECTION);

        click(panel, 100, 100);
        click(panel, MouseEvent.BUTTON3, 400, 100);
        assertTrue(schema.getConnectionLines().isEmpty());

        click(panel, 100, 100);
        press(panel, 400, 100);
        release(panel, 100, 100);
        assertTrue(schema.getConnectionLines().isEmpty());

        click(panel, 400, 100);
        click(panel, 100, 100);
        ConnectionLine line = onlyLine();
        assertSame(cpu, line.from());
        assertSame(compiler, line.to());
    }

    @Test
    public void deleteToolRemovesOnlyTargetReleasedOverWhereItWasPressed() {
        schema.addConnectionLine(compiler, cpu, List.of(), true);
        panel.setTool(DrawingPanel.Tool.TOOL_DELETE);

        press(panel, 250, 100);
        release(panel, 250, 140);
        press(panel, 100, 100);
        release(panel, 400, 100);
        assertEquals(1, schema.getConnectionLines().size());
        assertEquals(List.of(cpu, compiler), schema.getAllElements());

        click(panel, 250, 100);
        assertTrue(schema.getConnectionLines().isEmpty());

        panel.setTool(DrawingPanel.Tool.TOOL_DELETE);
        click(panel, 100, 100);
        assertEquals(List.of(cpu), schema.getAllElements());
        assertEquals(2, toolUses.get());
    }

    @Test
    public void clickSelectsOnlyClickedElementOrLine() {
        schema.addConnectionLine(compiler, cpu, List.of(), true);
        cpu.setSelected(true);

        click(panel, 100, 100);
        assertTrue(compiler.isSelected());
        assertFalse(cpu.isSelected());

        click(panel, 250, 100);
        assertTrue(onlyLine().isSelected());
        assertFalse(compiler.isSelected());
    }

    @Test
    public void draggingUnselectedElementMovesOnlyThatElement() {
        compiler.setSelected(true);

        dragAndDrop(panel, 400, 100, 400, 250);

        assertEquals(new Point(400, 250), location(cpu.getSchemaPoint()));
        assertEquals(new Point(100, 100), location(compiler.getSchemaPoint()));
    }

    @Test
    public void draggingLineAddsWaypointWhichRightClickRemoves() {
        schema.addConnectionLine(compiler, cpu, List.of(), true);
        ConnectionLine line = onlyLine();

        press(panel, 250, 100);
        dragTo(panel, 250, 160);
        dragTo(panel, 250, 180);
        dragTo(panel, -5, 180);
        release(panel, 250, 180);
        assertEquals(List.of(new Point(250, 180)), waypoints(line));

        press(panel, MouseEvent.BUTTON3, 250, 180);
        release(panel, MouseEvent.BUTTON3, 250, 300);
        assertEquals(List.of(new Point(250, 180)), waypoints(line));

        click(panel, MouseEvent.BUTTON3, 250, 180);
        assertTrue(line.getPoints().isEmpty());
    }

    @Test
    public void draggingOnEmptyCanvasSelectsElementsInsideBackwardsDrawnRectangle() {
        Rectangle topEdge = new Rectangle(20, 40, 141, 1);

        press(panel, 160, 160);
        dragTo(panel, 20, 40);
        assertTrue(hasPixel(paint(panel), topEdge, SELECTION));

        release(panel, 20, 40);
        assertFalse(hasPixel(paint(panel), topEdge, SELECTION));
        assertTrue(compiler.isSelected());
        assertFalse(cpu.isSelected());

        click(panel, 600, 300);
        assertFalse(compiler.isSelected());
    }

    @Test
    public void draggingBorderResizesElementWhileOppositeEdgeStaysPut() {
        Rectangle bounds = compiler.getRectangle();
        dragAndDrop(panel, 100, bounds.y, 100, bounds.y - 15);
        assertEquals(new Rectangle(bounds.x, bounds.y - 15, bounds.width, bounds.height + 15), compiler.getRectangle());

        bounds = compiler.getRectangle();
        dragAndDrop(panel, bounds.x, compiler.getY(), bounds.x - 15, compiler.getY());
        assertEquals(new Rectangle(bounds.x - 15, bounds.y, bounds.width + 15, bounds.height), compiler.getRectangle());

        bounds = compiler.getRectangle();
        int bottom = bounds.y + bounds.height;
        dragAndDrop(panel, 100, bottom, 100, bottom + 15);
        assertEquals(new Rectangle(bounds.x, bounds.y, bounds.width, bounds.height + 15), compiler.getRectangle());
    }

    @Test
    public void hoverShowsResizeCursorOnBorderAndHighlightsWaypoint() {
        int bottom = compiler.getRectangle().y + compiler.getRectangle().height;
        schema.addConnectionLine(compiler, cpu, List.of(P.of(250, 200)), true);
        Rectangle aroundWaypoint = new Rectangle(245, 195, 11, 11);

        moveTo(panel, 100, bottom);
        assertEquals(Cursor.S_RESIZE_CURSOR, panel.getCursor().getType());
        assertFalse(hasPixel(paint(panel), aroundWaypoint, LABEL));

        moveTo(panel, 252, 201);
        assertEquals(Cursor.DEFAULT_CURSOR, panel.getCursor().getType());
        assertTrue(hasPixel(paint(panel), aroundWaypoint, LABEL));
    }

    @Test
    public void changingToolDiscardsUnfinishedConnectionAndNoToolMeansMoving() {
        panel.setTool(DrawingPanel.Tool.TOOL_CONNECTION);
        click(panel, 100, 100);

        panel.setTool(DrawingPanel.Tool.TOOL_CONNECTION);
        click(panel, 400, 100);
        click(panel, 100, 100);
        assertSame(cpu, onlyLine().from());

        panel.setTool(DrawingPanel.Tool.TOOL_CONNECTION);
        panel.setTool(null);
        dragAndDrop(panel, 100, 100, 100, 250);
        assertEquals(new Point(100, 250), location(compiler.getSchemaPoint()));
    }

    @Test
    public void gridSettingsReachSchemaAndDotsArePaintedOnlyWhenEnabled() {
        panel.setUsingGrid(true);
        panel.setGridGap(20);
        BufferedImage image = paint(panel);
        assertEquals(GRID, image.getRGB(20, 10));
        assertEquals(BACKGROUND, image.getRGB(20, 11));

        panel.setUsingGrid(false);
        assertEquals(BACKGROUND, paint(panel).getRGB(20, 10));
        assertFalse(schema.useSchemaGrid());

        panel.setUsingGrid(true);
        panel.setGridGap(25);
        image = paint(panel);
        assertEquals(GRID, image.getRGB(25, 10));
        assertEquals(BACKGROUND, image.getRGB(20, 10));
        assertEquals(25, schema.getSchemaGridGap());
    }

    private ConnectionLine onlyLine() {
        assertEquals(1, schema.getConnectionLines().size());
        return schema.getConnectionLines().get(0);
    }

    private static List<Point> waypoints(ConnectionLine line) {
        return line.getPoints().stream().map(SchemaTestSupport::location).collect(Collectors.toList());
    }

    private static boolean hasPixel(BufferedImage image, Rectangle area, int rgb) {
        for (int x = area.x; x < area.x + area.width; x++) {
            for (int y = area.y; y < area.y + area.height; y++) {
                if (image.getRGB(x, y) == rgb) {
                    return true;
                }
            }
        }
        return false;
    }
}
