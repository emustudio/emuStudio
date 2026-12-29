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
import java.awt.event.AWTEventListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeListener;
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
 * <p>
 * Windows of the same {@link net.emustudio.emulib.ui.Window#dock(String) group} are docked in one Swing window. Keys go
 * only to the docked window which was used last.
 */
public final class SwingDisplay implements Display {
    private static final Logger LOGGER = LoggerFactory.getLogger(SwingDisplay.class);
    private static final String FOCUS_OWNER = "permanentFocusOwner";
    private static final int UNDOCK_SHIFT = 40; // so the user sees that there are two windows

    private final FrameScheduler scheduler = new FrameScheduler();
    private final Map<WindowWidget, DockPane> panes = new LinkedHashMap<>();
    private final Map<Window, SwingWindow> byWindow = new HashMap<>();
    private final Map<WindowWidget, Rectangle> bounds = new WeakHashMap<>();
    private final KeyEventDispatcher keys = this::dispatch;
    private final PropertyChangeListener focus = e -> focusMoved((Component) e.getNewValue());
    private final AWTEventListener mouse = this::mousePressed;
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
    public boolean canShowComponents() {
        return true;
    }

    @Override
    public void show(WindowWidget window) {
        onSwingThread(() -> {
            if (!window.isOpen()) {
                return;
            }
            DockPane open = panes.get(window);
            if (open != null) {
                open.getHost().toFront(open);
                return;
            }
            if (panes.isEmpty()) {
                listen();
            }
            DockPane pane = new DockPane(window, scheduler, this::toggleDock);
            panes.put(window, pane);
            try {
                pane.start();
                SwingWindow dock = findDock(pane, false);
                if (dock == null) {
                    open(pane, bounds.get(window), false);
                } else {
                    dock.dock(pane, bounds.get(window));
                    updateHeaders();
                    dock.toFront(pane);
                }
            } catch (RuntimeException e) {
                LOGGER.error("Could not show window \"{}\"", window.getTitle(), e);
                window.close();
            }
        });
    }

    @Override
    public void close(WindowWidget window) {
        onSwingThread(() -> {
            DockPane pane = panes.remove(window);
            if (pane == null) {
                return;
            }
            if (panes.isEmpty()) {
                stopListening();
            }
            if (pane.getHost() != null) {
                bounds.put(window, pane.getHost().getBounds(pane));
                removeFromHost(pane);
            }
            pane.dispose();
            window.userFocusLost();
            updateHeaders();
            window.closed();
        });
    }

    /**
     * Opens a new Swing window with the pane.
     */
    private void open(DockPane pane, Rectangle bounds, boolean undocked) {
        SwingWindow window = new SwingWindow(pane, pane.getWidget().isModal() ? dialogOwner() : owner);
        window.setUndocked(undocked);
        window.getWindow().setIconImages(windowIcon);
        byWindow.put(window.getWindow(), window);
        updateHeaders();
        window.open(bounds);
    }

    private void removeFromHost(DockPane pane) {
        SwingWindow host = pane.getHost();
        host.remove(pane);
        if (host.getPanes().isEmpty()) {
            byWindow.remove(host.getWindow());
        }
    }

    /**
     * Undocks the pane to its own window; if it is there already, docks it back.
     */
    private void toggleDock(DockPane pane) {
        SwingWindow host = pane.getHost();
        Rectangle place = host.getBounds(pane);
        if (host.getPanes().size() > 1) {
            removeFromHost(pane);
            pane.getWidget().userFocusLost();
            place.translate(UNDOCK_SHIFT, UNDOCK_SHIFT);
            open(pane, place, true);
            pane.focusContent();
            return;
        }
        SwingWindow dock = findDock(pane, true);
        if (dock != null) {
            removeFromHost(pane);
            pane.getWidget().userFocusLost();
            dock.setUndocked(false);
            dock.dock(pane, place);
            updateHeaders();
            dock.toFront(pane);
        }
    }

    /**
     * Finds another Swing window for the pane.
     *
     * @param pane     pane
     * @param undocked true to use also a window which the user undocked, if there is no other
     * @return window with panes of the same group; null if there is none
     */
    private SwingWindow findDock(DockPane pane, boolean undocked) {
        SwingWindow result = null;
        for (DockPane other : panes.values()) {
            SwingWindow host = other.getHost();
            if (host == null || host == pane.getHost() || !other.getWidget().docksTo(pane.getWidget())) {
                continue;
            }
            if (!host.isUndocked()) {
                return host;
            }
            if (undocked && result == null) {
                result = host;
            }
        }
        return result;
    }

    private void updateHeaders() {
        for (SwingWindow window : byWindow.values()) {
            window.updateHeaders(window.getPanes().size() > 1 || findDock(window.getActive(), true) != null);
        }
    }

    private void listen() {
        KeyboardFocusManager manager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        manager.addKeyEventDispatcher(keys);
        manager.addPropertyChangeListener(FOCUS_OWNER, focus);
        Toolkit.getDefaultToolkit().addAWTEventListener(mouse, AWTEvent.MOUSE_EVENT_MASK);
    }

    private void stopListening() {
        KeyboardFocusManager manager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        manager.removeKeyEventDispatcher(keys);
        manager.removePropertyChangeListener(FOCUS_OWNER, focus);
        Toolkit.getDefaultToolkit().removeAWTEventListener(mouse);
    }

    private void focusMoved(Component component) {
        SwingWindow window = (component == null) ? null : byWindow.get(windowOf(component));
        if (window != null) {
            window.focusMoved(component);
        }
    }

    /**
     * A docked window is used also when the user clicks on something without the focus, e.g. on a toolbar.
     */
    private void mousePressed(AWTEvent event) {
        if (event.getID() != MouseEvent.MOUSE_PRESSED) {
            return;
        }
        DockPane pane = DockPane.of((Component) event.getSource());
        if (pane != null && !pane.isActive()) {
            pane.getHost().activate(pane);
            pane.focusContent();
        }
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
        for (DockPane pane : panes.values()) {
            if (pane.getWidget().isModal() && pane.getHost() != null) {
                result = pane.getHost().getWindow();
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

    private static Window windowOf(Component component) {
        return (component instanceof Window) ? (Window) component : SwingUtilities.getWindowAncestor(component);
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
        Window window = windowOf(focus);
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
        DockPane pane = DockPane.of(focus);
        WindowWidget widget = ((pane != null) ? pane : swingWindow.getActive()).getWidget();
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
        if (focus instanceof JTextComponent && ((JTextComponent) focus).isEditable()) {
            // Escape cancels editing of a cell and closes a list of choices, but other fields do not use it
            return e.getKeyCode() != KeyEvent.VK_ESCAPE || focus.getParent() instanceof JTable
                    || focus.getParent() instanceof JComboBox;
        }
        if (focus instanceof JTable) {
            return e.getKeyCode() != KeyEvent.VK_ESCAPE && !TableView.leavesTable((JTable) focus, e);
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
