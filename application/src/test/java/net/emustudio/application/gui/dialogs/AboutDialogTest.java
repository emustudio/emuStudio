/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;

import static org.junit.Assert.*;

public class AboutDialogTest {

    @Test
    public void testCopiedDetailsNameVersionComputerAndSystem() {
        String text = AboutDialog.toText(AboutDialog.details("Altair 8800"));

        assertTrue(text, text.startsWith("emuStudio\nVersion: "));
        assertTrue(text, text.contains("\nComputer: Altair 8800\n"));
        assertTrue(text, text.contains("\nJava: " + System.getProperty("java.version")));
        assertTrue(text, text.contains("\nSystem: " + System.getProperty("os.name")));
    }

    @Test
    public void testLogoLooksTheSameAfterTwoLevelsOfTheDive() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            LogoView logo = new LogoView(() -> {});
            logo.setSize(logo.getPreferredSize());
            logo.setForeground(Color.BLACK);
            logo.setBackground(Color.WHITE);

            BufferedImage start = paint(logo, 0);
            assertTrue(difference(start, paint(logo, 1)) > 50); // colors are swapped
            assertTrue(difference(start, paint(logo, 1.999)) < 5); // the last frame continues with the first one
        });
    }

    private static BufferedImage paint(LogoView logo, double depth) {
        BufferedImage image = new BufferedImage(logo.getWidth(), logo.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(logo.getBackground());
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
        logo.setDepth(depth);
        logo.paint(g);
        g.dispose();
        return image;
    }

    /**
     * @return average difference of pixels, from 0 to 255
     */
    private static double difference(BufferedImage a, BufferedImage b) {
        long sum = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                sum += Math.abs((a.getRGB(x, y) & 0xFF) - (b.getRGB(x, y) & 0xFF));
            }
        }
        return sum / (double) (a.getWidth() * a.getHeight());
    }
}
