/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;
import net.miginfocom.swing.MigLayout;
import org.junit.Test;

import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JToolBar;
import javax.swing.JToggleButton;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DisplayWindowTest extends AbstractSwingTest {
    @Test
    public void dockGrowsDownwardWithoutResizingTheMonitorAndReleasesInputOnHideAndFocusLoss() {
        GUI gui = mock(GUI.class);
        XtKeyboardContext keyboard = mock(XtKeyboardContext.class);
        keyboard.keyPressed(isA(KeyEvent.class));
        keyboard.keyReleased(isA(KeyEvent.class));
        AtomicInteger releases = new AtomicInteger();
        keyboard.releaseKeys();
        expectLastCall().andStubAnswer(() -> {
            releases.incrementAndGet();
            return null;
        });
        expect(gui.button("")).andStubAnswer(() -> new JButton(""));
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
                XtKeyboardPanel keys = findComponent(window, XtKeyboardPanel.class, panel -> true);
                assertFalse(toggle.isFocusable());
                assertFalse(keys.isVisible());
                for (KeyListener listener : monitor.getKeyListeners()) {
                    listener.keyPressed(new KeyEvent(monitor, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_A, 'a'));
                    listener.keyReleased(new KeyEvent(monitor, KeyEvent.KEY_RELEASED, 0, 0, KeyEvent.VK_A, 'a'));
                }

                window.setBounds(80, 90, 900, 590);
                window.validate();
                Rectangle collapsed = window.getBounds();
                Rectangle monitorBounds = monitor.getBounds();
                assertTrue(monitorBounds.height > 0);

                toggle.doClick(0);
                assertTrue(keys.isVisible());
                assertEquals("Hide keyboard", toggle.getToolTipText());
                assertEquals(new Rectangle(collapsed.x, collapsed.y, collapsed.width,
                        collapsed.height + keys.getPreferredSize().height), window.getBounds());
                assertEquals(monitorBounds, monitor.getBounds());

                JToggleButton ctrl = findComponent(window, JToggleButton.class,
                        button -> "Ctrl".equals(button.getAccessibleContext().getAccessibleName()));
                ctrl.setSelected(true);
                int beforeFocusLoss = releases.get();
                WindowEvent lostFocus = new WindowEvent(window, WindowEvent.WINDOW_LOST_FOCUS);
                window.getWindowFocusListeners()[0].windowLostFocus(lostFocus);
                assertEquals(beforeFocusLoss + 1, releases.get());
                assertFalse(ctrl.isSelected());

                toggle.doClick(0);
                assertEquals(beforeFocusLoss + 2, releases.get());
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

    @Test
    public void panelContainsAll83KeysAndLatchesOnlyTheModifiers() {
        GUI gui = mock(GUI.class);
        expect(gui.button("")).andStubAnswer(() -> new JButton(""));
        XtKeyboardContext keyboard = mock(XtKeyboardContext.class);
        List<Integer> events = new ArrayList<>();
        keyboard.setOverlayKey(anyInt(), anyBoolean());
        expectLastCall().andStubAnswer(() -> {
            int scan = getCurrentArgument(0);
            boolean down = getCurrentArgument(1);
            events.add(down ? scan : scan | 0x80);
            return null;
        });
        replay(gui, keyboard);

        runOnEdt(() -> {
            XtKeyboardPanel panel = new XtKeyboardPanel(gui, keyboard);
            assertEquals(83, panel.getComponentCount());
            Set<Integer> scans = new HashSet<>();
            Set<Integer> modifiers = new HashSet<>();
            for (Component component : panel.getComponents()) {
                AbstractButton button = (AbstractButton) component;
                button.setSize(40, 40);
                mouse(button, MouseEvent.MOUSE_PRESSED);
                if (button instanceof JToggleButton) {
                    assertTrue(events.isEmpty());
                    mouse(button, MouseEvent.MOUSE_RELEASED);
                    assertTrue(button.isSelected());
                    modifiers.add(events.get(0));
                    mouse(button, MouseEvent.MOUSE_PRESSED);
                    mouse(button, MouseEvent.MOUSE_RELEASED);
                    assertFalse(button.isSelected());
                } else {
                    assertEquals(1, events.size());
                    mouse(button, MouseEvent.MOUSE_RELEASED);
                }
                int scan = events.get(0);
                assertTrue("Unexpected or duplicate scan code " + scan, scan >= 1 && scan <= 83 && scans.add(scan));
                assertEquals(List.of(scan, scan | 0x80), events);
                events.clear();
            }
            assertEquals(Set.of(0x1d, 0x2a, 0x36, 0x38), modifiers);
        });
        verify(gui, keyboard);
    }

    private static void mouse(AbstractButton button, int id) {
        button.dispatchEvent(new MouseEvent(button, id, 0, 0, 10, 10, 1, false, MouseEvent.BUTTON1));
    }
}
