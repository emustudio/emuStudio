/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema.elements;

import net.emustudio.application.gui.components.P;
import net.emustudio.application.gui.schema.SchemaPalette;
import net.emustudio.application.gui.schema.SchemaTestSupport;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.Test;

import java.awt.*;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ElementTest {

    @Test
    public void lightThemeUsesReferenceGradientsForAllPluginTypes() {
        P center = P.of(120, 80);
        assertLightGradient(new Element(center, PLUGIN_TYPE.COMPILER, "compiler", "compiler.jar"), 0xeeefff);
        assertLightGradient(new Element(center, PLUGIN_TYPE.CPU, "cpu", "cpu.jar"), 0xffeeee);
        assertLightGradient(new Element(center, PLUGIN_TYPE.MEMORY, "memory", "memory.jar"), 0xeeeeee);
        assertLightGradient(new Element(center, PLUGIN_TYPE.DEVICE, "device", "device.jar"), 0xe0e0e0);
    }

    private void assertLightGradient(Element element, int tint) {
        BufferedImage image = new BufferedImage(240, 160, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            element.draw(graphics, true, SchemaPalette.LIGHT);
        } finally {
            graphics.dispose();
        }

        Rectangle bounds = element.getRectangle();
        int x = bounds.x + bounds.width - 15;
        Color top = new Color(image.getRGB(x, bounds.y + 1));
        Color bottom = new Color(image.getRGB(x, bounds.y + bounds.height - 1));
        Color expected = new Color(tint);
        assertTrue(top.getRed() >= 254 && top.getGreen() >= 254 && top.getBlue() >= 254);
        assertEquals(expected.getRed(), bottom.getRed(), 1);
        assertEquals(expected.getGreen(), bottom.getGreen(), 1);
        assertEquals(expected.getBlue(), bottom.getBlue(), 1);
    }

    @Test
    public void measureMoveSizeAndBorderChecksUseElementGeometry() {
        Element element = new Element(P.of(100, 100), PLUGIN_TYPE.COMPILER, "compiler", "compiler.jar");
        Graphics2D graphics = SchemaTestSupport.createGraphics();
        try {
            element.setSize(10, 20);
            element.measure(graphics);
        } finally {
            graphics.dispose();
        }

        Rectangle rect = element.getRectangle();
        assertTrue(element.getWidth() >= 80);
        assertTrue(element.getHeight() >= 50);
        assertTrue(element.crossesArea(new Point(rect.x, rect.y), new Point(rect.x + rect.width, rect.y + rect.height)));
        assertEquals(Element.Border.TOP, element.borderAt(new Point(element.getX(), rect.y)));
        assertEquals(Element.Border.BOTTOM, element.borderAt(new Point(element.getX(), rect.y + rect.height)));
        assertEquals(Element.Border.LEFT, element.borderAt(new Point(rect.x, element.getY())));
        assertEquals(Element.Border.RIGHT, element.borderAt(new Point(rect.x + rect.width, element.getY())));

        element.move(P.of(130, 140));

        assertEquals(130, element.getX());
        assertEquals(140, element.getY());
        assertEquals(130 - element.getWidth() / 2, element.getRectangle().x);
    }

    @Test
    public void saveAndConfigConstructorsPreservePluginMetadata() {
        Element direct = new Element(P.of(40, 50), PLUGIN_TYPE.DEVICE, "device", "device.jar");
        PluginConfig saved = direct.save();
        PluginConfig config = SchemaTestSupport.pluginConfig("cpu-id", PLUGIN_TYPE.CPU, "cpu.jar", 13, 17);
        config.setSchemaLabel("Processor");
        Element fromConfig = new Element(config);
        Element memory = new Element(
                SchemaTestSupport.pluginConfig("mem-id", PLUGIN_TYPE.MEMORY, "memory.jar", 1, 2)
        );
        Element compiler = new Element(
                SchemaTestSupport.pluginConfig("comp-id", PLUGIN_TYPE.COMPILER, "compiler.jar", 3, 4)
        );

        assertEquals("device", saved.getPluginName());
        assertEquals("device.jar", saved.getPluginFile());
        assertEquals(SchemaPoint.of(40, 50), saved.getSchemaPoint());
        assertEquals("cpu-id", fromConfig.save().getPluginId());
        assertEquals("cpu-id", fromConfig.save().getPluginName());
        assertEquals("Processor", fromConfig.save().getSchemaLabel().orElseThrow());
        assertEquals(13, fromConfig.getX());
        assertEquals(17, fromConfig.getY());
        assertEquals(1, memory.getX());
        assertEquals(2, memory.getY());
        assertEquals(3, compiler.getX());
        assertEquals(4, compiler.getY());
        assertTrue(direct.toString().contains("device"));
    }
}
