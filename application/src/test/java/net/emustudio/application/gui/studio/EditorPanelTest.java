/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.studio;

import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.editor.TabbedEditor;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.swing.SwingDisplay;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.ui.Dialogs;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;

public class EditorPanelTest extends AbstractSwingTest {
    private EditorPanel panel;
    private JFrame frame;
    private JSplitPane split;

    @Before
    public void setUp() {
        Dialogs dialogs = mock(Dialogs.class);
        panel = onEdt(() -> {
            TabbedEditor editor = new TabbedEditor(dialogs, null);
            return new EditorPanel(
                    dialogs, new PluginWindows(new SwingDisplay()), editor, mock(VirtualComputer.class),
                    new ProgramLoaders(mock(EmulationController.class)),
                    new ProjectActions(dialogs, mock(AppSettings.class), editor, List.of())
            );
        });
        frame = showInFrame(panel);
        split = findComponent(panel, JSplitPane.class, pane -> pane.getOrientation() == JSplitPane.VERTICAL_SPLIT);
    }

    @After
    public void tearDown() {
        if (panel != null) {
            runOnEdt(panel::dispose);
        }
    }

    @Test
    public void testOutputHasQuarterOfHeightWhenWindowIsEnlargedBeforePainting() {
        runOnEdt(() -> {
            resize(700);
            resize(1600);
            paint();

            assertEquals(split.getHeight() / 4.0, outputHeight(), 15);
        });
    }

    @Test
    public void testMovedDividerKeepsOutputHeightWhenWindowIsEnlarged() {
        runOnEdt(() -> {
            resize(700);
            paint();
            split.setDividerLocation(300);
            frame.validate();
            int height = outputHeight();

            resize(1600);

            assertEquals(height, outputHeight());
        });
    }

    private void resize(int height) {
        frame.setSize(900, height);
        frame.validate();
    }

    private void paint() {
        Graphics graphics = new BufferedImage(900, 1600, BufferedImage.TYPE_INT_RGB).createGraphics();
        try {
            panel.paint(graphics);
        } finally {
            graphics.dispose();
        }
    }

    private int outputHeight() {
        return split.getBottomComponent().getHeight();
    }
}
