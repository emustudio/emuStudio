/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

public class SwingIconsTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private LookAndFeel originalLook;

    @Before
    public void setUp() throws Exception {
        OnSwing.run(() -> {
            originalLook = UIManager.getLookAndFeel();
            FlatLightLaf.setup();
        });
    }

    @After
    public void tearDown() throws Exception {
        OnSwing.call(() -> {
            UIManager.setLookAndFeel(originalLook);
            return null;
        });
    }

    @Test
    public void testIconFollowsTheme() throws Exception {
        URL url = image("icon.png", 22, Color.RED);
        image("icon-dark.png", 22, Color.GREEN);
        Icon icon = SwingIcons.load(url);
        assertEquals(Color.RED, paint(icon, 1));

        OnSwing.run(FlatDarkLaf::setup);

        assertEquals(Color.GREEN, paint(icon, 1));
    }

    @Test
    public void testLargeImageIsUsedOnHiDpi() throws Exception {
        URL url = image("icon.png", 22, Color.RED);
        image("icon@2x.png", 44, Color.BLUE);
        Icon icon = SwingIcons.load(url);

        assertEquals(22, icon.getIconWidth());
        assertEquals(Color.RED, paint(icon, 1));
        assertEquals(Color.BLUE, paint(icon, 2));
    }

    @Test
    public void testIconWithoutSiblingsIsUsedEverywhere() throws Exception {
        Icon icon = SwingIcons.load(image("icon.png", 22, Color.RED));

        OnSwing.run(FlatDarkLaf::setup);

        assertEquals(Color.RED, paint(icon, 2));
    }

    @Test
    public void testDisabledButtonHasGrayIcon() throws Exception {
        URL url = image("icon.png", 22, Color.RED);
        image("icon@2x.png", 44, Color.RED);

        Icon disabled = OnSwing.call(() -> new JButton(SwingIcons.load(url)).getDisabledIcon());

        assertNotNull(disabled);
        Color color = paint(disabled, 1);
        assertEquals(color.getRed(), color.getGreen());
    }

    @Test
    public void testIconIsScaledToSize() throws Exception {
        Icon icon = SwingIcons.load(image("icon.png", 22, Color.RED), 16);

        assertEquals(16, icon.getIconWidth());
        assertEquals(16, icon.getIconHeight());
        BufferedImage painted = paintImage(icon, 1);
        assertEquals(Color.RED, new Color(painted.getRGB(15, 15), true));
        assertEquals(0, painted.getRGB(17, 17));
    }

    @Test
    public void testSvgIconFollowsThemeInAnySize() throws Exception {
        Path file = folder.getRoot().toPath().resolve("icon.svg");
        Files.writeString(
                file, "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"20\" height=\"20\">"
                        + "<rect width=\"20\" height=\"20\" fill=\"#6E6E6E\"/></svg>"
        );
        Icon icon = SwingIcons.load(file.toUri().toURL());
        Color light = paint(icon, 2);
        assertEquals(20, icon.getIconWidth());
        assertEquals(UIManager.getColor("Actions.Grey"), light);

        OnSwing.run(FlatDarkLaf::setup);

        assertEquals(UIManager.getColor("Actions.Grey"), paint(icon, 2));
        assertNotEquals(light, paint(icon, 2));
        assertEquals(16, SwingIcons.load(file.toUri().toURL(), 16).getIconWidth());
    }

    private URL image(String name, int size, Color color) throws IOException {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, size, size);
        g.dispose();
        File file = new File(folder.getRoot(), name);
        ImageIO.write(image, "png", file);
        return file.toURI().toURL();
    }

    private static Color paint(Icon icon, int scale) throws Exception {
        return new Color(paintImage(icon, scale).getRGB(10 * scale, 10 * scale), true);
    }

    private static BufferedImage paintImage(Icon icon, int scale) throws Exception {
        return OnSwing.call(() -> {
            BufferedImage image = new BufferedImage(30 * scale, 30 * scale, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = image.createGraphics();
            g.scale(scale, scale);
            icon.paintIcon(new JLabel(), g, 0, 0);
            g.dispose();
            return image;
        });
    }
}
