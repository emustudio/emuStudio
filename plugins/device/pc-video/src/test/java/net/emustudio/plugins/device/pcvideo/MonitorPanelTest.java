/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;

import static org.junit.Assert.*;

public class MonitorPanelTest {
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

    private static void paintMonitor(boolean monochrome, BufferedImage guestFrame, BufferedImage canvas)
            throws Exception {
        SwingUtilities.invokeAndWait(() -> paintMonitor(new MonitorPanel(monochrome, () -> guestFrame), canvas));
    }

    private static void paintMonitor(MonitorPanel monitor, BufferedImage canvas) {
        monitor.setSize(canvas.getWidth(), canvas.getHeight());
        Graphics2D graphics = canvas.createGraphics();
        try {
            monitor.paint(graphics);
        } finally {
            graphics.dispose();
        }
    }

    @Test
    public void mdaOpensAtNativeBezelSizeForReadableText() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            MonitorPanel monitor = new MonitorPanel(true, () -> solidFrame(720, 350, Color.BLACK));

            assertEquals(new Dimension(1462, 1014), monitor.getPreferredSize());
        });
    }

    @Test
    public void cgaRasterStaysInsideTheBezelWhenThePanelIsWiderThanTheMonitor() throws Exception {
        Color guestColor = new Color(0x21a4d7);
        BufferedImage guestFrame = solidFrame(640, 400, guestColor);
        // Extra width leaves a 100-pixel margin on each side at native bezel height.
        BufferedImage panel = new BufferedImage(1669, 1015, BufferedImage.TYPE_INT_RGB);

        paintMonitor(false, guestFrame, panel);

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
        BufferedImage halfSizePanel = new BufferedImage(731, 507, BufferedImage.TYPE_INT_RGB);

        paintMonitor(true, guestFrame, halfSizePanel);

        assertEquals(guestColor.getRGB(), halfSizePanel.getRGB(101, 89));
        assertEquals(guestColor.getRGB(), halfSizePanel.getRGB(532, 412));
        assertNotEquals(guestColor.getRGB(), halfSizePanel.getRGB(100, 89));
        assertNotEquals(guestColor.getRGB(), halfSizePanel.getRGB(533, 412));
    }

    @Test
    public void cgaPowerKnobSwitchesTheRasterAndIndicatorOffAndOn() throws Exception {
        Color guestColor = new Color(0x21a4d7);
        BufferedImage guestFrame = solidFrame(640, 400, guestColor);
        BufferedImage canvas = new BufferedImage(1669, 1015, BufferedImage.TYPE_INT_RGB);

        SwingUtilities.invokeAndWait(() -> {
            MonitorPanel monitor = new MonitorPanel(false, () -> guestFrame);
            paintMonitor(monitor, canvas);
            int indicatorOn = canvas.getRGB(1406, 498);
            assertEquals(guestColor.getRGB(), canvas.getRGB(500, 300));

            monitor.dispatchEvent(new MouseEvent(monitor, MouseEvent.MOUSE_CLICKED, 0,
                    0, 1410, 579, 1, false, MouseEvent.BUTTON1));
            paintMonitor(monitor, canvas);
            assertTrue(new Color(canvas.getRGB(500, 300)).getGreen() < 10);
            assertTrue(new Color(canvas.getRGB(1406, 498)).getGreen() < new Color(indicatorOn).getGreen());

            monitor.dispatchEvent(new MouseEvent(monitor, MouseEvent.MOUSE_CLICKED, 0,
                    0, 1410, 579, 1, false, MouseEvent.BUTTON1));
            paintMonitor(monitor, canvas);
            assertEquals(guestColor.getRGB(), canvas.getRGB(500, 300));
            assertEquals(indicatorOn, canvas.getRGB(1406, 498));
        });
    }

    @Test
    public void mdaKnobsAdjustContrastAndBrightnessOnTheScaledDisplay() throws Exception {
        Color guestColor = new Color(0x306030);
        BufferedImage guestFrame = new BufferedImage(720, 350, BufferedImage.TYPE_INT_RGB);
        guestFrame.getRaster().setRect(solidFrame(360, 350, guestColor).getRaster());
        BufferedImage canvas = new BufferedImage(731, 607, BufferedImage.TYPE_INT_RGB);

        SwingUtilities.invokeAndWait(() -> {
            MonitorPanel monitor = new MonitorPanel(true, () -> guestFrame);
            paintMonitor(monitor, canvas);
            assertEquals(guestColor.getRGB(), canvas.getRGB(150, 200));

            monitor.dispatchEvent(new MouseWheelEvent(monitor, MouseEvent.MOUSE_WHEEL, 0, 0,
                    633, 370, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, -3));
            paintMonitor(monitor, canvas);
            assertTrue(new Color(canvas.getRGB(150, 200)).getGreen() > guestColor.getGreen());
            assertEquals(Color.BLACK.getRGB(), canvas.getRGB(480, 200));

            monitor.dispatchEvent(new MouseEvent(monitor, MouseEvent.MOUSE_PRESSED, 0, InputEvent.BUTTON1_DOWN_MASK,
                    633, 428, 1, false, MouseEvent.BUTTON1));
            monitor.dispatchEvent(new MouseEvent(monitor, MouseEvent.MOUSE_DRAGGED, 0, InputEvent.BUTTON1_DOWN_MASK,
                    633, 404, 0, false, MouseEvent.NOBUTTON));
            paintMonitor(monitor, canvas);
            assertTrue(new Color(canvas.getRGB(480, 200)).getGreen() > 0);
            assertEquals(guestColor.getRGB(), guestFrame.getRGB(0, 0));
        });
    }
}
