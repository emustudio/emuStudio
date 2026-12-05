/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.plugins.device.pcvideo.api.VideoContext;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;

/**
 * Displays the guest raster inside a front-on IBM CRT bezel.
 */
final class MonitorPanel extends JPanel {
    private final VideoContext video;
    private final BufferedImage bezel;
    private final Rectangle raster;

    MonitorPanel(VideoContext video) {
        this.video = video;
        boolean monochrome = video.isMonochrome();
        // Raster bounds in bezel pixels, inset so the curved glass leaves every guest pixel visible.
        if (monochrome) {
            bezel = loadBezel("ibm-5151-monitor.png");
            raster = new Rectangle(202, 178, 864, 648);
        } else {
            bezel = loadBezel("ibm-5153-monitor.png");
            raster = new Rectangle(198, 148, 912, 684);
        }
        setBackground(new Color(0x171817));
        // At native bezel size the 80-column MDA raster gives each character 10.8 px of width.
        int width = monochrome ? bezel.getWidth() : 1020;
        setPreferredSize(new Dimension(width, width * bezel.getHeight() / bezel.getWidth()));
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            double scale = Math.min((double) getWidth() / bezel.getWidth(), (double) getHeight() / bezel.getHeight());
            g.translate((getWidth() - bezel.getWidth() * scale) / 2, (getHeight() - bezel.getHeight() * scale) / 2);
            g.scale(scale, scale);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(bezel, 0, 0, null);
            BufferedImage frame = video.image();
            boolean reduced = raster.width * scale < frame.getWidth() || raster.height * scale < frame.getHeight();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, reduced ? RenderingHints.VALUE_INTERPOLATION_BILINEAR
                    : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(frame, raster.x, raster.y, raster.width, raster.height, null);
        } finally {
            g.dispose();
        }
    }

    private static BufferedImage loadBezel(String name) {
        try (var input = MonitorPanel.class.getResourceAsStream(name)) {
            if (input == null) throw new IOException("Missing " + name);
            BufferedImage image = ImageIO.read(input);
            if (image == null) throw new IOException("Invalid " + name);
            return image;
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot load the IBM monitor background", failure);
        }
    }
}
