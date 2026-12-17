/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.Test;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.Map;

import static org.junit.Assert.*;

public class ElementTest {

    @Test
    public void lightThemeFadesFromWhiteToPluginTypeTint() {
        Map<PLUGIN_TYPE, Integer> tints = Map.of(
                PLUGIN_TYPE.COMPILER, 0xeeefff,
                PLUGIN_TYPE.CPU, 0xffeeee,
                PLUGIN_TYPE.MEMORY, 0xeeeeee,
                PLUGIN_TYPE.DEVICE, 0xe0e0e0);

        tints.forEach((type, tint) -> {
            Element element = new Element(P.of(120, 80), type, type.name(), type.name() + ".jar");
            BufferedImage image = new BufferedImage(240, 160, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                element.draw(graphics, true, SchemaPalette.LIGHT);
            } finally {
                graphics.dispose();
            }

            Rectangle bounds = element.getRectangle();
            int x = bounds.x + bounds.width - 15;
            assertColor(0xffffff, image.getRGB(x, bounds.y + 1), type);
            assertColor(tint, image.getRGB(x, bounds.y + bounds.height - 1), type);
        });
    }

    @Test
    public void measuredElementKeepsMinimumSizeAndDetectsBordersAroundItsCentre() {
        Element element = new Element(P.of(100, 100), PLUGIN_TYPE.COMPILER, "compiler", "compiler.jar");
        Graphics2D graphics = SchemaTestSupport.createGraphics();
        try {
            element.setSize(10, 20);
            element.measure(graphics);
        } finally {
            graphics.dispose();
        }

        Rectangle rect = element.getRectangle();
        assertTrue(rect.width >= 138 && rect.height >= 54);
        assertTrue(element.crossesArea(rect.getLocation(), new Point(rect.x + rect.width, rect.y + rect.height)));
        assertEquals(Element.Border.TOP, element.borderAt(new Point(element.getX(), rect.y)));
        assertEquals(Element.Border.BOTTOM, element.borderAt(new Point(element.getX(), rect.y + rect.height)));
        assertEquals(Element.Border.LEFT, element.borderAt(new Point(rect.x, element.getY())));
        assertEquals(Element.Border.RIGHT, element.borderAt(new Point(rect.x + rect.width, element.getY())));

        element.move(P.of(130, 140));
        assertEquals(new Rectangle(130 - rect.width / 2, 140 - rect.height / 2, rect.width, rect.height),
                element.getRectangle());
    }

    @Test
    public void saveKeepsPluginMetadataFromDirectAndConfiguredElements() {
        PluginConfig config = SchemaTestSupport.pluginConfig("cpu-id", PLUGIN_TYPE.CPU, "cpu.jar", 13, 17);
        config.setSchemaLabel("Processor");

        PluginConfig direct = new Element(P.of(40, 50), PLUGIN_TYPE.DEVICE, "device", "device.jar").save();
        PluginConfig configured = new Element(config).save();

        assertEquals("device", direct.getPluginName());
        assertEquals("device.jar", direct.getPluginFile());
        assertEquals(SchemaPoint.of(40, 50), direct.getSchemaPoint());
        assertEquals("cpu-id", configured.getPluginId());
        assertEquals("Processor", configured.getSchemaLabel().orElseThrow());
        assertEquals(SchemaPoint.of(13, 17), configured.getSchemaPoint());
    }

    private static void assertColor(int expected, int actual, PLUGIN_TYPE type) {
        Color want = new Color(expected);
        Color got = new Color(actual);
        String message = type + " expected " + want + " but was " + got;
        assertTrue(message, Math.abs(want.getRed() - got.getRed()) <= 1
                && Math.abs(want.getGreen() - got.getGreen()) <= 1
                && Math.abs(want.getBlue() - got.getBlue()) <= 1);
    }
}
