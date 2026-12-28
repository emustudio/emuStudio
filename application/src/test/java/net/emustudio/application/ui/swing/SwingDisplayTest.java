/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.PluginWindows;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.TextScreen;
import net.emustudio.emulib.ui.Window;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.WindowEvent;
import java.awt.event.WindowFocusListener;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static java.awt.event.KeyEvent.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * Shows real windows, so it needs a display.
 */
public class SwingDisplayTest {
    private SwingDisplay display;
    private PluginWindows windows;

    @Before
    public void setUp() {
        assumeFalse("Needs a display", GraphicsEnvironment.isHeadless());
        display = new SwingDisplay();
        windows = new PluginWindows(display);
    }

    @After
    public void tearDown() {
        if (windows != null) {
            windows.closeAll();
        }
    }

    @Test
    public void testWindowIsShownAndEscapeClosesIt() throws Exception {
        AtomicInteger closes = new AtomicInteger();
        Window window = windows.window("Plugin").onClose(closes::incrementAndGet);
        window.label("Hello");

        window.show();
        java.awt.Window shown = await("Plugin");
        OnSwing.run(() -> {
            JRootPane root = ((RootPaneContainer) shown).getRootPane();
            Object action = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke(VK_ESCAPE, 0));
            root.getActionMap().get(action).actionPerformed(null);
        });

        assertFalse(window.isOpen());
        assertEquals(1, closes.get());
        OnSwing.run(() -> assertFalse(shown.isDisplayable()));
    }

    @Test
    public void testReopenedWindowHasItsLastBounds() throws Exception {
        Window window = windows.window("Bounds");
        window.label("Hello");
        window.show();
        java.awt.Window first = await("Bounds");
        Rectangle moved = new Rectangle(40, 50, 333, 222);
        OnSwing.run(() -> first.setBounds(moved));

        window.close();
        window.show();
        java.awt.Window second = await("Bounds");

        OnSwing.run(() -> assertEquals(moved.getSize(), second.getSize()));
    }

    @Test
    public void testClosingAllDisposesWindows() throws Exception {
        windows.window("First").show();
        java.awt.Window first = await("First");

        windows.closeAll();

        OnSwing.run(() -> assertFalse(first.isDisplayable()));
    }

    @Test
    public void testWindowGetsKeysWhichFocusedWidgetDoesNotUse() throws Exception {
        List<Key> keys = new ArrayList<>();
        Window window = windows.window("Keys").onKey(event -> keys.add(event.getKey()));
        window.button("Button", () -> {
        });
        window.textField("Field");
        window.show();
        java.awt.Window shown = await("Keys");

        OnSwing.run(() -> {
            JButton button = OnSwing.findOne(shown, JButton.class);
            JTextField field = OnSwing.findOne(shown, JTextField.class);

            assertTrue(display.dispatch(press(button, VK_A, 'a')));
            assertFalse("The button uses Space", display.dispatch(press(button, VK_SPACE, ' ')));
            assertFalse("The field uses letters", display.dispatch(press(field, VK_B, 'b')));
        });

        assertEquals(List.of(Key.of(Key.Code.A)), keys);
    }

    @Test
    public void testFocusedScreenGetsKeysBeforeWindow() throws Exception {
        List<String> got = new ArrayList<>();
        Window window = windows.window("Screen").onKey(event -> got.add("window " + event.getKey()));
        TextScreen screen = window.textScreen(10, 2);
        screen.onKey(event -> {
            got.add("screen " + event.getKey());
            return event.getKey().getCode() == Key.Code.TAB;
        });
        window.show();
        java.awt.Window shown = await("Screen");

        OnSwing.run(() -> {
            Component target = OnSwing.find(shown, JComponent.class).stream()
                    .filter(c -> c instanceof SwingDisplay.KeyTarget)
                    .findFirst().orElseThrow();
            assertTrue(display.dispatch(press(target, VK_TAB, '\t')));
            assertTrue(display.dispatch(press(target, VK_F1, CHAR_UNDEFINED)));
        });

        assertEquals(List.of("screen Tab", "screen F1", "window F1"), got);
    }

    @Test
    public void testLostFocusReachesScreenAndWindow() throws Exception {
        List<String> got = new CopyOnWriteArrayList<>();
        Window window = windows.window("Focus").onKey(focusRecorder("window", got));
        window.pixelScreen(10, 10).onKey(focusRecorder("pixels", got));
        window.textScreen(10, 2).onKey(focusRecorder("text", got));
        window.show();
        java.awt.Window shown = await("Focus");

        OnSwing.run(() -> {
            got.clear(); // the real focus could move while the window opened
            for (Component target : OnSwing.find(shown, Component.class)) {
                if (target instanceof SwingDisplay.KeyTarget) {
                    for (FocusListener listener : target.getFocusListeners()) {
                        listener.focusLost(new FocusEvent(target, FocusEvent.FOCUS_LOST));
                    }
                }
            }
            assertEquals(List.of("pixels", "text"), List.copyOf(got));
            got.clear();
            for (WindowFocusListener listener : shown.getWindowFocusListeners()) {
                listener.windowLostFocus(new WindowEvent(shown, WindowEvent.WINDOW_LOST_FOCUS));
            }
            assertEquals(List.of("window"), List.copyOf(got));
            got.clear();
        });
        window.close();

        OnSwing.await("lost focus of closed window", () -> got.contains("window"));
        assertTrue(got.containsAll(List.of("pixels", "text")));
    }

    private static KeyListener focusRecorder(String name, List<String> events) {
        return new KeyListener() {
            @Override
            public boolean keyChanged(KeyEvent event) {
                return false;
            }

            @Override
            public void focusLost() {
                events.add(name);
            }
        };
    }

    private static java.awt.event.KeyEvent press(Component source, int keyCode, char keyChar) {
        return new java.awt.event.KeyEvent(source, KEY_PRESSED, 0, 0, keyCode, keyChar);
    }

    private static java.awt.Window await(String title) throws Exception {
        java.awt.Window[] found = new java.awt.Window[1];
        OnSwing.await("window " + title, () -> {
            for (java.awt.Window window : java.awt.Window.getWindows()) {
                if (window.isShowing() && title.equals(titleOf(window))) {
                    found[0] = window;
                    return true;
                }
            }
            return false;
        });
        return found[0];
    }

    private static String titleOf(java.awt.Window window) {
        if (window instanceof Frame) {
            return ((Frame) window).getTitle();
        }
        return (window instanceof Dialog) ? ((Dialog) window).getTitle() : null;
    }
}
