/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import net.miginfocom.swing.MigLayout;
import org.junit.Test;

import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JToolBar;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.event.WindowEvent;
import java.util.Arrays;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DisplayWindowTest extends AbstractSwingTest {
    @Test
    public void dockGrowsDownwardWithoutResizingTheMonitorAndReleasesInputOnHideAndFocusLoss() {
        GUI gui = mock(GUI.class);
        VideoContext.Keyboard keyboard = mock(VideoContext.Keyboard.class);
        JPanel keys = onEdt(() -> {
            JPanel panel = new JPanel();
            panel.setPreferredSize(new Dimension(560, 145));
            return panel;
        });
        expect(keyboard.createPanel(gui)).andReturn(keys);
        keyboard.releaseKeys();
        expectLastCall().times(3);
        expect(gui.toolBar()).andAnswer(JToolBar::new);
        expect(gui.toolbarButton(anyObject(Action.class))).andAnswer(() -> {
            Action action = getCurrentArgument(0);
            assertNotNull(action.getValue(Action.SMALL_ICON));
            return new JButton(action);
        });
        expect(gui.panel(anyString(), anyString(), anyString())).andAnswer(() -> new JPanel(
                new MigLayout((String) getCurrentArgument(0), getCurrentArgument(1), getCurrentArgument(2))));
        replay(gui, keyboard);

        runOnEdt(() -> {
            DisplayWindow window = new DisplayWindow(null, new PcVideo(false), keyboard, gui);
            try {
                MonitorPanel monitor = findComponent(window, MonitorPanel.class, panel -> true);
                JButton toggle = findButtonByTooltip(window, "Show keyboard");
                assertTrue(Arrays.asList(monitor.getKeyListeners()).contains(keyboard));
                assertFalse(toggle.isFocusable());
                assertFalse(keys.isVisible());

                window.setBounds(80, 90, 900, 590);
                window.validate();
                Rectangle collapsed = window.getBounds();
                Rectangle monitorBounds = monitor.getBounds();
                assertTrue(monitorBounds.height > 0);

                toggle.doClick(0);
                assertTrue(keys.isVisible());
                assertEquals("Hide keyboard", toggle.getToolTipText());
                assertEquals(new Rectangle(collapsed.x, collapsed.y, collapsed.width, collapsed.height + 145),
                        window.getBounds());
                assertEquals(monitorBounds, monitor.getBounds());

                WindowEvent lostFocus = new WindowEvent(window, WindowEvent.WINDOW_LOST_FOCUS);
                window.getWindowFocusListeners()[0].windowLostFocus(lostFocus);

                toggle.doClick(0);
                assertFalse(keys.isVisible());
                assertEquals("Show keyboard", toggle.getToolTipText());
                assertEquals(collapsed, window.getBounds());
                assertEquals(monitorBounds, monitor.getBounds());
            } finally {
                window.dispose();
            }
        });
        verify(gui, keyboard);
    }
}
