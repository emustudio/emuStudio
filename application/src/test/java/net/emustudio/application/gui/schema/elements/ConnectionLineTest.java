/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema.elements;

import net.emustudio.application.gui.components.P;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.SchemaPalette;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.Test;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class ConnectionLineTest {

    @Test
    public void pointManagementMovementAndConnectionConversionWork() {
        Element compiler = new Element(P.of(40, 50), PLUGIN_TYPE.COMPILER, "compiler", "compiler.jar");
        Element cpu = new Element(P.of(160, 50), PLUGIN_TYPE.CPU, "cpu", "cpu.jar");
        ConnectionLine line = new ConnectionLine(compiler, cpu, List.of(P.of(100, 80)), true);
        P point = line.getPoints().get(0);

        assertSame(point, line.findPoint(new Point(100, 80)));
        assertTrue(line.isAreaCrossingPoint(new Point(95, 75), new Point(105, 85)));

        line.movePoint(point, P.of(110, 90));
        assertEquals(110, point.ix());
        assertEquals(90, point.iy());

        line.moveAllPoints(10, 10, new java.util.function.Function<P, P>() {
            @Override
            public P apply(P p) {
                return P.of(p.ix(), p.iy());
            }
        });
        assertEquals(120, point.ix());
        assertEquals(100, point.iy());

        line.addPoint(0, P.of(70, 60));
        assertEquals(2, line.getPoints().size());
        line.removePoint(point);
        assertEquals(1, line.getPoints().size());
        assertTrue(line.containsElement(compiler));

        Element replacement = new Element(P.of(200, 60), PLUGIN_TYPE.DEVICE, "device", "device.jar");
        line.replaceElement(cpu, replacement);
        Element replacementCompiler = new Element(P.of(30, 60), PLUGIN_TYPE.COMPILER, "replacement", "replacement.jar");
        line.replaceElement(compiler, replacementCompiler);

        PluginConnection connection = line.toPluginConnection();
        assertEquals(replacementCompiler.save().getPluginId(), connection.getFromPluginId());
        assertEquals(replacement.save().getPluginId(), connection.getToPluginId());
        assertEquals(List.of(SchemaPoint.of(70, 60)), connection.getSchemaPoints());
    }

    @Test
    public void crossingHelpersAndGeometryDetectionWorkForStraightAndBentLines() {
        Element compiler = new Element(P.of(100, 50), PLUGIN_TYPE.COMPILER, "compiler", "compiler.jar");
        Element cpu = new Element(P.of(320, 50), PLUGIN_TYPE.CPU, "cpu", "cpu.jar");
        ConnectionLine straightLine = new ConnectionLine(compiler, cpu, List.<P>of(), false);
        ConnectionLine bentLine = new ConnectionLine(compiler, cpu, List.of(P.of(210, 80)), true);

        assertTrue(ConnectionLine.isAreaCrossingPoint(new Point(0, 0), new Point(50, 50), new Point(25, 25)));
        assertTrue(ConnectionLine.isAreaCrossing(new Point(0, 0), new Point(100, 100), new Point(40, 0), new Point(60, 120)));
        assertEquals(0, straightLine.findCrossingPoint(new Point(210, 50)));
        assertTrue(bentLine.isAreaCrossing(new Point(200, 70), new Point(220, 90)));
    }

    @Test
    public void drawsArrowheadsAtTheCorrectEndsAfterMovingABlock() {
        Element compiler = new Element(P.of(100, 100), PLUGIN_TYPE.COMPILER, "compiler", "compiler.jar");
        Element cpu = new Element(P.of(300, 100), PLUGIN_TYPE.CPU, "cpu", "cpu.jar");
        ConnectionLine oneWay = new ConnectionLine(compiler, cpu, Collections.emptyList(), false);
        ConnectionLine twoWay = new ConnectionLine(compiler, cpu, Collections.emptyList(), true);
        int color = SchemaPalette.LIGHT.connection.getRGB();
        BufferedImage oneWayImage = draw(oneWay);
        int rightOfCompiler = compiler.getRectangle().x + compiler.getWidth() + 6;
        int leftOfCpu = cpu.getRectangle().x - 6;
        assertEquals(0, oneWayImage.getRGB(rightOfCompiler, 102));
        assertEquals(color, oneWayImage.getRGB(leftOfCpu, 102));
        assertEquals(color, draw(twoWay).getRGB(rightOfCompiler, 102));

        Graphics2D graphics = oneWayImage.createGraphics();
        try {
            cpu.measure(graphics);
            cpu.move(P.of(100, 290));
        } finally {
            graphics.dispose();
        }
        BufferedImage moved = draw(oneWay);
        assertEquals(color, moved.getRGB(102, cpu.getRectangle().y - 6));
        assertEquals(0, moved.getRGB(rightOfCompiler, 102));
        assertEquals(0, oneWay.findCrossingPoint(new Point(100, 200)));
        assertEquals(-1, oneWay.findCrossingPoint(new Point(200, 100)));
    }

    @Test
    public void roundsOrthogonalBendsAndFindsSegmentsForWaypointEditing() {
        Element compiler = new Element(P.of(100, 100), PLUGIN_TYPE.COMPILER, "compiler", "compiler.jar");
        Element cpu = new Element(P.of(300, 260), PLUGIN_TYPE.CPU, "cpu", "cpu.jar");
        ConnectionLine line = new ConnectionLine(compiler, cpu, List.of(P.of(220, 100), P.of(220, 260)), true);
        BufferedImage image = draw(line);
        assertEquals(SchemaPalette.LIGHT.connection.getRGB(), image.getRGB(220, 180));
        assertEquals(0, image.getRGB(220, 100));
        assertEquals(1, line.findCrossingPoint(new Point(220, 180)));
        assertEquals(0, line.findCrossingPoint(new Point(193, 100)));
        assertEquals(-1, line.findCrossingPoint(new Point(180, 150)));

        Graphics2D graphics = image.createGraphics();
        try {
            ConnectionLine.drawSketch(graphics, compiler, null, P.of(200, 140),
                    Arrays.asList(P.of(-10, -10), P.of(70, 60)));
            ConnectionLine.highlightPoint(P.of(70, 60), graphics);
        } finally {
            graphics.dispose();
        }
        assertNotEquals(0, image.getRGB(Schema.MIN_LEFT_MARGIN, Schema.MIN_TOP_MARGIN));
        assertNotEquals(0, image.getRGB(70, 60));
    }

    private BufferedImage draw(ConnectionLine line) {
        BufferedImage image = new BufferedImage(400, 400, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            line.draw(graphics, true, SchemaPalette.LIGHT);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    @Test
    public void crossingPointLookupHandlesTailSegmentsMissesAndDegenerateLines() {
        Element compiler = new Element(P.of(100, 50), PLUGIN_TYPE.COMPILER, "compiler", "compiler.jar");
        Element cpu = new Element(P.of(320, 50), PLUGIN_TYPE.CPU, "cpu", "cpu.jar");
        ConnectionLine bentLine = new ConnectionLine(compiler, cpu, Collections.singletonList(P.of(210, 50)), false);

        assertEquals(1, bentLine.findCrossingPoint(new Point(220, 50)));
        assertEquals(-1, bentLine.findCrossingPoint(new Point(225, 90)));
        assertEquals(-1, bentLine.findCrossingPoint(null));
        assertFalse(bentLine.isAreaCrossing(new Point(0, 0), new Point(10, 10)));

        P original = bentLine.getPoints().get(0).copy();
        bentLine.movePoint(P.of(999, 999), P.of(1, 1));
        assertEquals(original.ix(), bentLine.getPoints().get(0).ix());
        assertEquals(original.iy(), bentLine.getPoints().get(0).iy());

        Element overlappingCompiler = new Element(P.of(40, 50), PLUGIN_TYPE.COMPILER, "compiler", "compiler.jar");
        Element overlappingCpu = new Element(P.of(40, 50), PLUGIN_TYPE.CPU, "cpu", "cpu.jar");
        ConnectionLine degenerateLine = new ConnectionLine(overlappingCompiler, overlappingCpu, Collections.emptyList(), true);

        assertFalse(degenerateLine.isAreaCrossing(new Point(30, 30), new Point(60, 60)));
        assertEquals(-1, degenerateLine.findCrossingPoint(new Point(40, 50)));
    }
}
