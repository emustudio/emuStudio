/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.*;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class DrawingPanelTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private ComputerConfig config;
    private Element cpu;
    private DrawingPanel panel;

    @Before
    public void setUp() throws Exception {
        config = ComputerConfig.create("Test", folder.getRoot().toPath().resolve("computer.toml"));
        config.setCPU(PluginConfig.create(
                "cpu", PluginDescriptor.Type.CPU, "CPU", "cpu.jar", SchemaPoint.of(300, 200), Config.inMemory()
        ));
        SwingUtilities.invokeAndWait(() -> {
            Schema schema = new Schema(config, new AppSettings(Config.inMemory(), RunMode.GUI));
            cpu = schema.getAllElements().get(0);
            panel = new DrawingPanel(schema);
            panel.setSize(800, 600);
            Graphics2D graphics = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
            schema.measure(graphics);
            graphics.dispose();
        });
    }

    @After
    public void tearDown() {
        config.close();
    }

    @Test
    public void testPluginIsSelectedInTheZoomedSchema() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            panel.setZoom(0.5);
            click(new Point(300, 200));
            assertFalse(cpu.isSelected());
            click(viewPoint(new Point(300, 200)));
            assertTrue(cpu.isSelected());
        });
    }

    @Test
    public void testPlaceIsChosenInSchemaCoordinates() throws Exception {
        List<Point> places = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            panel.setZoom(0.5);
            panel.setPlacement(places::add);
            click(viewPoint(new Point(300, 200)));
            assertFalse("the click only chooses the place", cpu.isSelected());

            panel.setPlacement(null);
            click(viewPoint(new Point(300, 200)));
        });
        assertEquals(List.of(new Point(300, 200)), places);
    }

    @Test
    public void testGuardKeepsTheSelection() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            panel.setInteractionGuard(() -> false);
            click(viewPoint(new Point(300, 200)));
            assertFalse(cpu.isSelected());
        });
    }

    @Test
    public void testNodeFollowsThePointerBeyondTheTopEdge() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Point grabbed = viewPoint(new Point(300, 200));
            panel.dispatchEvent(event(MouseEvent.MOUSE_PRESSED, InputEvent.BUTTON1_DOWN_MASK, grabbed));
            for (int y : new int[]{100, 0, -100}) {
                Point pointer = viewPoint(new Point(300, y));
                panel.dispatchEvent(event(MouseEvent.MOUSE_DRAGGED, InputEvent.BUTTON1_DOWN_MASK, pointer));
                assertEquals(y, cpu.getY());
            }
            panel.dispatchEvent(event(MouseEvent.MOUSE_RELEASED, 0, viewPoint(new Point(300, -100))));
            assertTrue("the canvas grows with the node", viewPoint(cpu.getRectangle().getLocation()).y >= 0);
        });
    }

    @Test
    public void testDraggedBorderResizesTheNodeUntilItsMinimum() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Rectangle original = cpu.getRectangle();
            Point border = new Point((int) original.getMaxX() + 3, 200);

            drag(border, new Point((int) original.getMaxX() + 100, 210));
            Rectangle resized = new Rectangle(original.x, original.y, original.width + 100, original.height);
            assertEquals(resized, cpu.getRectangle());

            drag(new Point(original.x, 200), new Point(original.x + 10, 200));
            resized.setBounds(original.x + 10, original.y, original.width + 90, original.height);
            assertEquals(resized, cpu.getRectangle());

            drag(new Point(400, original.y), new Point(400, original.y + 500));
            assertEquals(resized, cpu.getRectangle());
        });
    }

    private void drag(Point from, Point to) {
        panel.dispatchEvent(event(MouseEvent.MOUSE_MOVED, 0, viewPoint(from)));
        panel.dispatchEvent(event(MouseEvent.MOUSE_PRESSED, InputEvent.BUTTON1_DOWN_MASK, viewPoint(from)));
        panel.dispatchEvent(event(MouseEvent.MOUSE_DRAGGED, InputEvent.BUTTON1_DOWN_MASK, viewPoint(to)));
        panel.dispatchEvent(event(MouseEvent.MOUSE_RELEASED, 0, viewPoint(to)));
    }

    private Point viewPoint(Point schemaPoint) {
        Point origin = panel.schemaPoint(new Point(0, 0));
        double zoom = panel.getZoom();
        return new Point((int) ((schemaPoint.x - origin.x) * zoom), (int) ((schemaPoint.y - origin.y) * zoom));
    }

    private void click(Point point) {
        panel.dispatchEvent(event(MouseEvent.MOUSE_PRESSED, InputEvent.BUTTON1_DOWN_MASK, point));
        panel.dispatchEvent(event(MouseEvent.MOUSE_RELEASED, 0, point));
        panel.dispatchEvent(event(MouseEvent.MOUSE_CLICKED, 0, point));
    }

    private MouseEvent event(int id, int modifiers, Point point) {
        return new MouseEvent(panel, id, 0, modifiers, point.x, point.y, 1, false, MouseEvent.BUTTON1);
    }
}
