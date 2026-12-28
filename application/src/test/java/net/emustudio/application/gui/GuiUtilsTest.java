/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.util.SystemInfo;
import net.emustudio.application.settings.AppSettings;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.util.Locale;

import static org.easymock.EasyMock.createNiceMock;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.replay;
import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

public class GuiUtilsTest extends AbstractSwingTest {

    @Test
    public void testBundledFontsAreUsedOnLinux() throws Exception {
        assumeTrue(SystemInfo.isLinux);
        AppSettings settings = createNiceMock(AppSettings.class);
        expect(settings.getTheme()).andStubReturn(AppSettings.Theme.LIGHT);
        replay(settings);

        SwingUtilities.invokeAndWait(() -> {
            LookAndFeel original = UIManager.getLookAndFeel();
            try {
                GuiUtils.setupLookAndFeel(settings);

                assertEquals("Liberation Sans", new JLabel().getFont().getFamily(Locale.ROOT));
                assertEquals("Liberation Mono", new JTextField().getFont().getFamily(Locale.ROOT));
                Font bold = GuiUtils.monospaced(Font.BOLD, 20);
                assertEquals("Liberation Mono", bold.getFamily(Locale.ROOT));
                assertEquals(Font.BOLD, bold.getStyle());
                assertEquals(20, bold.getSize());
            } finally {
                FlatLaf.setPreferredFontFamily(null);
                FlatLaf.setPreferredMonospacedFontFamily(null);
                try {
                    UIManager.setLookAndFeel(original);
                } catch (UnsupportedLookAndFeelException e) {
                    throw new AssertionError(e);
                }
            }
        });
    }
}
