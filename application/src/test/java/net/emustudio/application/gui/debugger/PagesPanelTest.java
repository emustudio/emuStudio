/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.emulib.application.ui.Dialogs;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.util.Optional;

import static net.emustudio.application.gui.debugger.DebuggerWorkspace.button;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class PagesPanelTest {
    private static final String BACKWARD_PROMPT = "Please enter number of pages to backward";
    private static final String FORWARD_PROMPT = "Please enter number of pages to forward";

    @Test
    public void navigationButtonsMoveTheModelPage() {
        DebugTableModel model = mock(DebugTableModel.class);
        PagesPanel panel = new PagesPanel(model, mock(Dialogs.class), new EmuStudioGui());

        button(panel, "Go to the first page").doClick(0);
        button(panel, "Go to the previous page").doClick(0);
        button(panel, "Go to the current page").doClick(0);
        button(panel, "Go to the next page").doClick(0);

        verify(model).firstPage();
        verify(model).previousPage();
        verify(model).currentPage();
        verify(model).nextPage();
    }

    @Test
    public void seekButtonsAskForPageCountStartingAtTenAndRememberTheLastValue() {
        DebugTableModel model = mock(DebugTableModel.class);
        Dialogs dialogs = mock(Dialogs.class);
        when(dialogs.readInteger(BACKWARD_PROMPT, "Seek", 10)).thenReturn(Optional.of(3));
        when(dialogs.readInteger(FORWARD_PROMPT, "Seek", 3)).thenReturn(Optional.of(5));
        when(dialogs.readInteger(BACKWARD_PROMPT, "Seek", 5)).thenReturn(Optional.empty());
        PagesPanel panel = new PagesPanel(model, dialogs, new EmuStudioGui());

        button(panel, "Seek pages backward").doClick(0);
        button(panel, "Seek pages forward").doClick(0);
        button(panel, "Seek pages backward").doClick(0);

        verify(dialogs).readInteger(BACKWARD_PROMPT, "Seek", 10);
        verify(dialogs).readInteger(FORWARD_PROMPT, "Seek", 3);
        verify(dialogs).readInteger(BACKWARD_PROMPT, "Seek", 5);
        verify(model).seekBackwardPage(3);
        verify(model).seekForwardPage(5);
    }

    @Test
    public void rightmostFoldToggleFollowsModelState() {
        DebugTableModel model = new DebugTableModel();
        PagesPanel panel = new PagesPanel(model, mock(Dialogs.class), new EmuStudioGui());
        Container toolbar = panel.toolbar();
        Component rightmost = toolbar.getComponent(toolbar.getComponentCount() - 1);
        JToggleButton fold = (JToggleButton) button(panel, "Fold identical repeats");

        fold.doClick(0);

        assertSame(fold, rightmost);
        assertNotNull(fold.getIcon());
        assertTrue(model.isFoldRepeats());

        model.setFoldRepeats(false);

        assertFalse(fold.isSelected());
    }
}
