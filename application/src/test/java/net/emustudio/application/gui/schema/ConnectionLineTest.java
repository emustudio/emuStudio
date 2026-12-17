/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.Test;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.Function;

import static net.emustudio.application.gui.schema.SchemaTestSupport.location;
import static org.junit.Assert.*;

public class ConnectionLineTest {
    private static final int CONNECTION = SchemaPalette.LIGHT.connection.getRGB();

    @Test
    public void waypointEditingAndElementReplacementReachPluginConnection() {
        Element compiler = element(PLUGIN_TYPE.COMPILER, 40, 50);
        Element cpu = element(PLUGIN_TYPE.CPU, 160, 50);
        ConnectionLine line = new ConnectionLine(compiler, cpu, List.of(P.of(100, 80)), true);
        P waypoint = line.getPoints().get(0);

        assertSame(waypoint, line.findPoint(new Point(100, 80)));
        line.movePoint(waypoint, P.of(110, 90));
        line.movePoint(P.of(999, 999), P.of(1, 1));
        line.moveAllPoints(10, 10, Function.identity());
        assertEquals(new Point(120, 100), location(waypoint));

        line.addPoint(0, P.of(70, 60));
        line.removePoint(waypoint);
        Element device = element(PLUGIN_TYPE.DEVICE, 200, 60);
        Element otherCompiler = element(PLUGIN_TYPE.COMPILER, 30, 60);
        line.replaceElement(cpu, device);
        line.replaceElement(compiler, otherCompiler);

        PluginConnection connection = line.toPluginConnection();
        assertFalse(line.containsElement(compiler));
        assertEquals(otherCompiler.save().getPluginId(), connection.getFromPluginId());
        assertEquals(device.save().getPluginId(), connection.getToPluginId());
        assertEquals(List.of(SchemaPoint.of(70, 60)), connection.getSchemaPoints());
    }

    @Test
    public void crossingLookupFindsSegmentsAndAreasOfStraightBentAndDegenerateLines() {
        Element compiler = element(PLUGIN_TYPE.COMPILER, 100, 50);
        Element cpu = element(PLUGIN_TYPE.CPU, 320, 50);
        ConnectionLine straight = new ConnectionLine(compiler, cpu, List.of(), false);
        ConnectionLine bent = new ConnectionLine(compiler, cpu, List.of(P.of(210, 80)), true);
        ConnectionLine flat = new ConnectionLine(compiler, cpu, List.of(P.of(210, 50)), false);
        ConnectionLine degenerate = new ConnectionLine(
                element(PLUGIN_TYPE.COMPILER, 40, 50), element(PLUGIN_TYPE.CPU, 40, 50), List.of(), true);

        assertTrue(ConnectionLine.isAreaCrossingPoint(new Point(0, 0), new Point(50, 50), new Point(25, 25)));
        assertTrue(ConnectionLine.isAreaCrossing(new Point(0, 0), new Point(100, 100), new Point(40, 0), new Point(60, 120)));
        assertTrue(bent.isAreaCrossingPoint(new Point(205, 75), new Point(215, 85)));
        assertTrue(bent.isAreaCrossing(new Point(200, 70), new Point(220, 90)));
        assertFalse(flat.isAreaCrossing(new Point(0, 0), new Point(10, 10)));
        assertFalse(degenerate.isAreaCrossing(new Point(30, 30), new Point(60, 60)));

        assertEquals(0, straight.findCrossingPoint(new Point(210, 50)));
        assertEquals(1, flat.findCrossingPoint(new Point(220, 50)));
        assertEquals(-1, flat.findCrossingPoint(new Point(225, 90)));
        assertEquals(-1, flat.findCrossingPoint(null));
        assertEquals(-1, degenerate.findCrossingPoint(new Point(40, 50)));
    }

    @Test
    public void drawsArrowheadsAtCorrectEndsAfterMovingElement() {
        Element compiler = element(PLUGIN_TYPE.COMPILER, 100, 100);
        Element cpu = element(PLUGIN_TYPE.CPU, 300, 100);
        ConnectionLine oneWay = new ConnectionLine(compiler, cpu, List.of(), false);
        ConnectionLine twoWay = new ConnectionLine(compiler, cpu, List.of(), true);
        int rightOfCompiler = compiler.getRectangle().x + compiler.getWidth() + 6;
        int leftOfCpu = cpu.getRectangle().x - 6;

        BufferedImage oneWayImage = draw(oneWay);
        assertEquals(0, oneWayImage.getRGB(rightOfCompiler, 102));
        assertEquals(CONNECTION, oneWayImage.getRGB(leftOfCpu, 102));
        assertEquals(CONNECTION, draw(twoWay).getRGB(rightOfCompiler, 102));

        Graphics2D graphics = oneWayImage.createGraphics();
        try {
            cpu.measure(graphics);
        } finally {
            graphics.dispose();
        }
        cpu.move(P.of(100, 290));

        BufferedImage moved = draw(oneWay);
        assertEquals(CONNECTION, moved.getRGB(102, cpu.getRectangle().y - 6));
        assertEquals(0, moved.getRGB(rightOfCompiler, 102));
        assertEquals(0, oneWay.findCrossingPoint(new Point(100, 200)));
        assertEquals(-1, oneWay.findCrossingPoint(new Point(200, 100)));
    }

    @Test
    public void roundsOrthogonalBendsAndKeepsSketchInsideVisibleMargins() {
        Element compiler = element(PLUGIN_TYPE.COMPILER, 100, 100);
        Element cpu = element(PLUGIN_TYPE.CPU, 300, 260);
        ConnectionLine line = new ConnectionLine(compiler, cpu, List.of(P.of(220, 100), P.of(220, 260)), true);

        BufferedImage image = draw(line);
        assertEquals(CONNECTION, image.getRGB(220, 180));
        assertEquals(0, image.getRGB(220, 100));
        assertEquals(1, line.findCrossingPoint(new Point(220, 180)));
        assertEquals(0, line.findCrossingPoint(new Point(193, 100)));
        assertEquals(-1, line.findCrossingPoint(new Point(180, 150)));

        Graphics2D graphics = image.createGraphics();
        try {
            ConnectionLine.drawSketch(graphics, compiler, null, P.of(200, 140), List.of(P.of(-10, -10), P.of(70, 60)));
            ConnectionLine.highlightPoint(P.of(70, 60), graphics);
        } finally {
            graphics.dispose();
        }
        assertNotEquals(0, image.getRGB(Schema.MIN_LEFT_MARGIN, Schema.MIN_TOP_MARGIN));
        assertNotEquals(0, image.getRGB(70, 60));
    }

    private static Element element(PLUGIN_TYPE type, int x, int y) {
        String name = type.name().toLowerCase();
        return new Element(P.of(x, y), type, name, name + ".jar");
    }

    private static BufferedImage draw(ConnectionLine line) {
        BufferedImage image = new BufferedImage(400, 400, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            line.draw(graphics, true, SchemaPalette.LIGHT);
        } finally {
            graphics.dispose();
        }
        return image;
    }
}
