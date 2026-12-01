/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.adm3a.gui;

import net.emustudio.plugins.device.adm3a.api.Display;
import org.junit.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;

public class DisplayCanvasTest {

    @Test
    public void testAwtUpdatePreservesVisibleFrame() {
        BufferedImage frame = new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = frame.createGraphics();
        try (DisplayCanvas canvas = new DisplayCanvas(DisplayFont.FONT_ORIGINAL, Display.DUMMY)) {
            canvas.setSize(frame.getWidth(), frame.getHeight());
            graphics.setBackground(Color.BLACK);
            graphics.setColor(Color.WHITE);
            graphics.fillRect(2, 2, 6, 1);

            canvas.update(graphics);

            assertEquals(Color.WHITE.getRGB(), frame.getRGB(4, 2));
        } finally {
            graphics.dispose();
        }
    }
}
