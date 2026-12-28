/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import net.emustudio.emulib.ui.Dialogs;
import org.fife.ui.rtextarea.RTextArea;
import org.fife.ui.rtextarea.RTextScrollPane;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.mockito.Mockito.mock;

public class REditorTest {

    @Test
    public void testThemeSwitchChangesColorsAndKeepsZoomedFont() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            LookAndFeel originalLook = UIManager.getLookAndFeel();
            try {
                FlatLightLaf.setup();
                RTextScrollPane view = (RTextScrollPane) new REditor(mock(Dialogs.class)).getView();
                RTextArea text = view.getTextArea();
                Font zoomed = text.getFont().deriveFont(20f);
                text.setFont(zoomed);
                Color lightBackground = text.getBackground();
                Font lineNumbers = view.getGutter().getLineNumberFont();

                FlatDarkLaf.setup();
                SwingUtilities.updateComponentTreeUI(view);

                assertEquals(zoomed, text.getFont());
                assertEquals(lineNumbers, view.getGutter().getLineNumberFont());
                assertNotEquals(lightBackground, text.getBackground());
            } finally {
                try {
                    UIManager.setLookAndFeel(originalLook);
                } catch (UnsupportedLookAndFeelException e) {
                    throw new AssertionError(e);
                }
            }
        });
    }
}
