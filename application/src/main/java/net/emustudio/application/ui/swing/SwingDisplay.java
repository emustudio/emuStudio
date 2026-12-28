/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.WindowWidget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * Shows windows in Swing.
 * <p>
 * Keys go first to a focused screen with a key listener, then to the focused widget if it uses the key, then to the
 * listener of the window, and at last they keep their usual meaning (Escape closes the window, shortcuts of buttons).
 */
public final class SwingDisplay implements Display {
    private static final Logger LOGGER = LoggerFactory.getLogger(SwingDisplay.class);

    private final FrameScheduler scheduler = new FrameScheduler();
    private final Map<WindowWidget, SwingWindow> windows = new LinkedHashMap<>();
    private final Map<Window, SwingWindow> byWindow = new HashMap<>();
    private final Map<WindowWidget, Rectangle> bounds = new WeakHashMap<>();
    private final KeyEventDispatcher keys = this::dispatch;
    private volatile Window owner;
    private volatile List<Image> windowIcon = List.of();

    /**
     * Sets the window which owns plugin windows. They are shown above it and close with it.
     *
     * @param owner main window; null if plugin windows are on their own
     */
    public void setOwner(Window owner) {
        this.owner = owner;
    }

    /**
     * Sets the icon of windows shown from now on.
     *
     * @param icon image
     */
    public void setWindowIcon(URL icon) {
        this.windowIcon = SwingIcons.loadForWindow(icon);
    }

    @Override
    public boolean canShowWindows() {
        return true;
    }

    @Override
    public boolean canShowPixels() {
        return true;
    }

    @Override
    public void show(WindowWidget window) {
        onSwingThread(() -> {
            if (!window.isOpen()) {
                return;
            }
            SwingWindow open = windows.get(window);
            if (open != null) {
                open.toFront();
                return;
            }
            SwingWindow swingWindow = new SwingWindow(window, window.isModal() ? dialogOwner() : owner, scheduler);
            swingWindow.getWindow().setIconImages(windowIcon);
            if (windows.isEmpty()) {
                KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keys);
            }
            windows.put(window, swingWindow);
            byWindow.put(swingWindow.getWindow(), swingWindow);
            try {
                swingWindow.open(bounds.get(window));
            } catch (RuntimeException e) {
                LOGGER.error("Could not show window \"{}\"", window.getTitle(), e);
                window.close();
            }
        });
    }

    @Override
    public void close(WindowWidget window) {
        onSwingThread(() -> {
            SwingWindow swingWindow = windows.remove(window);
            if (swingWindow == null) {
                return;
            }
            byWindow.remove(swingWindow.getWindow());
            if (windows.isEmpty()) {
                KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keys);
            }
            bounds.put(window, swingWindow.close());
            window.closed();
        });
    }

    @Override
    public void sync() {
        if (SwingUtilities.isEventDispatchThread()) {
            return;
        }
        try {
            SwingUtilities.invokeAndWait(() -> {
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (InvocationTargetException e) {
            LOGGER.error("Could not wait for plugin windows", e);
        }
    }

    @Override
    public boolean isUIThread() {
        return SwingUtilities.isEventDispatchThread();
    }

    /**
     * A dialog must be above the last open dialog, because that one blocks other windows.
     */
    private Window dialogOwner() {
        Window result = null;
        for (SwingWindow window : windows.values()) {
            if (window.getWidget().isModal()) {
                result = window.getWindow();
            }
        }
        if (result == null) {
            result = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        }
        return (result != null && result.isShowing()) ? result : owner;
    }

    private static void onSwingThread(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeLater(action);
        }
    }

    // Package-private for tests
    boolean dispatch(KeyEvent e) {
        if (e.getID() == KeyEvent.KEY_TYPED || e.isConsumed()) {
            return false;
        }
        Component focus = e.getComponent();
        if (focus == null) {
            return false;
        }
        Window window = (focus instanceof Window) ? (Window) focus : SwingUtilities.getWindowAncestor(focus);
        SwingWindow swingWindow = byWindow.get(window);
        if (swingWindow == null) {
            return false;
        }
        Optional<net.emustudio.emulib.ui.KeyEvent> event = SwingKeys.toEvent(e);
        if (event.isEmpty()) {
            return false;
        }
        if (focus instanceof KeyTarget) {
            KeyTarget target = (KeyTarget) focus;
            if (target.hasKeyListener() && target.keyChanged(event.get())) {
                e.consume();
                return true;
            }
        } else if (usesKey(focus, e, window)) {
            return false;
        }
        WindowWidget widget = swingWindow.getWidget();
        if (widget.hasKeyListener() && widget.userKey(event.get())) {
            e.consume();
            return true;
        }
        return false;
    }

    /**
     * Tells whether the focused component, or a component around it, does something with the key.
     */
    private static boolean usesKey(Component focus, KeyEvent e, Window window) {
        if ((focus instanceof JTextComponent && ((JTextComponent) focus).isEditable()) || focus instanceof JTable) {
            return true;
        }
        KeyStroke stroke = KeyStroke.getKeyStrokeForEvent(e);
        for (Component c = focus; c != null && c != window; c = c.getParent()) {
            if (c instanceof JComponent) {
                JComponent component = (JComponent) c;
                if (c == focus && bound(component.getInputMap(JComponent.WHEN_FOCUSED), stroke)) {
                    return true;
                }
                if (bound(component.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT), stroke)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean bound(InputMap map, KeyStroke stroke) {
        return map != null && map.get(stroke) != null;
    }

    /**
     * A screen which gives keys to a plugin.
     */
    interface KeyTarget {

        boolean hasKeyListener();

        boolean keyChanged(net.emustudio.emulib.ui.KeyEvent event);
    }
}
