/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import com.electronwill.nightconfig.core.Config;
import com.formdev.flatlaf.util.UIScale;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.emulib.application.RunMode;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.swing.*;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import java.awt.*;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ArrowSplitPaneUITest extends AbstractSwingTest {
    private final AppSettings settings = new AppSettings(Config.inMemory(), RunMode.GUI);
    private LookAndFeel originalLook;

    @Before
    public void setUp() {
        originalLook = UIManager.getLookAndFeel();
    }

    @After
    public void tearDown() {
        onEdt(() -> {
            UIManager.setLookAndFeel(originalLook);
            return null;
        });
    }

    @Test
    public void testWholeArrowsAreDrawnInBothThemes() {
        runOnEdt(() -> {
            GuiUtils.setupLookAndFeel(settings);
            for (int orientation : new int[]{JSplitPane.HORIZONTAL_SPLIT, JSplitPane.VERTICAL_SPLIT}) {
                JSplitPane split = new JSplitPane(orientation, new JPanel(), new JPanel());
                split.setOneTouchExpandable(true);
                split.setDividerSize(ArrowSplitPaneUI.DIVIDER_SIZE);
                assertWholeArrows(split);

                settings.setTheme(AppSettings.Theme.DARK);
                GuiUtils.setupLookAndFeel(settings);
                split.updateUI();
                assertWholeArrows(split);

                settings.setTheme(AppSettings.Theme.LIGHT);
                GuiUtils.setupLookAndFeel(settings);
            }
        });
    }

    private static void assertWholeArrows(JSplitPane split) {
        split.setSize(300, 300);
        split.doLayout();
        split.setDividerLocation(150);
        split.doLayout();
        Container divider = ((BasicSplitPaneUI) split.getUI()).getDivider();
        divider.doLayout();

        assertEquals(2, divider.getComponentCount());
        for (Component button : divider.getComponents()) {
            Rectangle arrow = paintedArea(button);
            assertTrue(arrow + " in " + button.getSize(),
                    new Rectangle(1, 1, button.getWidth() - 2, button.getHeight() - 2).contains(arrow));
            assertTrue(arrow.toString(), Math.max(arrow.width, arrow.height) >= UIScale.scale(11));
        }
    }

    private static Rectangle paintedArea(Component component) {
        BufferedImage image = new BufferedImage(
                component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        component.paint(g);
        g.dispose();
        Rectangle area = new Rectangle(-1, -1);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (image.getRGB(x, y) >>> 24 > 0) {
                    area.add(new Rectangle(x, y, 1, 1));
                }
            }
        }
        return area;
    }
}
