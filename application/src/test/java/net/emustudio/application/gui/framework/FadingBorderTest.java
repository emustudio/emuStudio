/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.framework;

import net.emustudio.application.gui.AbstractSwingTest;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;

import static org.junit.Assert.*;

public class FadingBorderTest extends AbstractSwingTest {

    @Test
    public void borderFadesInFromTransparentEdgesAfterResize() {
        EmuStudioGui.FadingBorder border = new EmuStudioGui.FadingBorder(2, new Color(10, 20, 30));
        JPanel component = onEdt(JPanel::new);
        paint(border, component, 6, 6);

        BufferedImage image = paint(border, component, 7, 7);

        assertEquals(0, alpha(image.getRGB(6, 6)));
        assertEquals(127, alpha(image.getRGB(5, 5)), 1);
        assertEquals(0x0a141e, image.getRGB(5, 5) & 0xffffff);
        assertEquals(0, image.getRGB(3, 3));
    }

    @Test
    public void insetsReserveThicknessForTranslucentBorder() {
        EmuStudioGui.FadingBorder border = new EmuStudioGui.FadingBorder(4, Color.WHITE);

        Insets insets = border.getBorderInsets(onEdt(JPanel::new));

        assertEquals(new Insets(4, 4, 4, 4), insets);
        assertFalse(border.isBorderOpaque());
    }

    private static BufferedImage paint(EmuStudioGui.FadingBorder border, JComponent component, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            border.paintBorder(component, graphics, 0, 0, width, height);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static int alpha(int argb) {
        return argb >>> 24;
    }
}
