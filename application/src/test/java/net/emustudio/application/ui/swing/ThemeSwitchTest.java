/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import net.emustudio.application.Palette;
import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.WindowWidget;
import net.emustudio.emulib.ui.ComboField;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Style;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.swing.*;
import javax.swing.text.JTextComponent;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ThemeSwitchTest {
    private final WindowWidget window = (WindowWidget) new PluginWindows(Display.NONE).window("w");
    private LookAndFeel originalLook;
    private ContainerView content;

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
            if (content != null) {
                content.dispose();
            }
            UIManager.setLookAndFeel(originalLook);
            return null;
        });
    }

    @Test
    public void testColorsOfWidgetsFollowTheme() throws Exception {
        window.label("failed").style(Style.ERROR, Style.BOLD);
        JLabel styled = draw(JLabel.class);
        assertEquals(Palette.LIGHT.error, styled.getForeground());

        switchToDark();

        assertEquals(Palette.DARK.error, styled.getForeground());
        assertTrue(styled.getFont().isBold());
    }

    @Test
    public void testClearedStyleUsesColorOfNewTheme() throws Exception {
        Label label = window.label("failed").style(Style.ERROR);
        JLabel styled = draw(JLabel.class);
        switchToDark();

        label.style();

        OnSwing.await("plain color", () -> UIManager.getColor("Label.foreground").equals(styled.getForeground()));
    }

    @Test
    public void testComboFieldReportsEditsAfterSwitch() throws Exception {
        ComboField field = window.comboField("Baud", List.of());
        JComboBox<?> combo = draw(JComboBox.class);
        switchToDark();

        OnSwing.run(() -> ((JTextComponent) combo.getEditor().getEditorComponent()).setText("9600"));

        assertEquals("9600", field.getText());
    }

    private <T extends JComponent> T draw(Class<T> type) throws Exception {
        return OnSwing.call(() -> {
            content = new ContainerView(window, new FrameScheduler());
            content.start(null);
            return OnSwing.findOne(content.component(), type);
        });
    }

    private void switchToDark() throws Exception {
        OnSwing.run(() -> {
            FlatDarkLaf.setup();
            SwingUtilities.updateComponentTreeUI(content.component());
        });
    }
}
