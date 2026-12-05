/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class MonitorPanelTest {
    @Test
    public void mdaOpensAtNativeBezelSizeForReadableText() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            MonitorPanel monitor = new MonitorPanel(new PcVideo(true));

            assertEquals(new Dimension(1462, 1014), monitor.getPreferredSize());
        });
    }

    @Test
    public void cgaRasterStaysInsideTheBezelWhenThePanelIsWiderThanTheMonitor() throws Exception {
        Color guestColor = new Color(0x21a4d7);
        BufferedImage guestFrame = solidFrame(640, 400, guestColor);
        VideoContext video = videoContext(false, guestFrame);
        // Extra width leaves a 100-pixel margin on each side at native bezel height.
        BufferedImage panel = new BufferedImage(1669, 1015, BufferedImage.TYPE_INT_RGB);

        paintMonitor(video, panel);

        assertEquals(guestColor.getRGB(), panel.getRGB(298, 148));
        assertEquals(guestColor.getRGB(), panel.getRGB(1209, 831));
        assertNotEquals(guestColor.getRGB(), panel.getRGB(297, 148));
        assertNotEquals(guestColor.getRGB(), panel.getRGB(1210, 831));
        assertEquals(0xff171817, panel.getRGB(50, 500));
        assertEquals(0xff171817, panel.getRGB(1619, 500));
    }

    @Test
    public void mdaRasterFitsInsideItsOwnBezelWhenScaledDown() throws Exception {
        Color guestColor = new Color(0x21a4d7);
        BufferedImage guestFrame = solidFrame(720, 350, guestColor);
        VideoContext video = videoContext(true, guestFrame);
        BufferedImage halfSizePanel = new BufferedImage(731, 507, BufferedImage.TYPE_INT_RGB);

        paintMonitor(video, halfSizePanel);

        assertEquals(guestColor.getRGB(), halfSizePanel.getRGB(101, 89));
        assertEquals(guestColor.getRGB(), halfSizePanel.getRGB(532, 412));
        assertNotEquals(guestColor.getRGB(), halfSizePanel.getRGB(100, 89));
        assertNotEquals(guestColor.getRGB(), halfSizePanel.getRGB(533, 412));
    }

    private static VideoContext videoContext(boolean monochrome, BufferedImage guestFrame) {
        VideoContext video = mock(VideoContext.class);
        expect(video.isMonochrome()).andReturn(monochrome);
        expect(video.image()).andReturn(guestFrame);
        replay(video);
        return video;
    }

    private static BufferedImage solidFrame(int width, int height, Color color) {
        BufferedImage frame = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = frame.createGraphics();
        try {
            graphics.setColor(color);
            graphics.fillRect(0, 0, width, height);
        } finally {
            graphics.dispose();
        }
        return frame;
    }

    private static void paintMonitor(VideoContext video, BufferedImage canvas) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            MonitorPanel monitor = new MonitorPanel(video);
            monitor.setSize(canvas.getWidth(), canvas.getHeight());
            Graphics2D graphics = canvas.createGraphics();
            try {
                monitor.paint(graphics);
            } finally {
                graphics.dispose();
            }
        });
    }
}
