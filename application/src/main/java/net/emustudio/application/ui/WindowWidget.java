/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.Window;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * A plugin window. Its widgets are below each other.
 */
@ThreadSafe
public final class WindowWidget extends AbstractContainer<Window> implements Window {
    private final PluginWindows windows;
    private volatile Runnable onClose;
    private volatile KeyListener onKey;

    @GuardedBy("this")
    private String title;

    WindowWidget(PluginWindows windows, String title) {
        super(null);
        this.windows = Objects.requireNonNull(windows);
        this.title = Objects.requireNonNull(title);
    }

    @Override
    public void show() {
        if (windows.opening(this)) {
            getDisplay().show(this);
        }
    }

    @Override
    public void close() {
        if (windows.closing(this)) {
            getDisplay().close(this);
        }
    }

    @Override
    public boolean isOpen() {
        return windows.isOpen(this);
    }

    @Override
    public Window title(String title) {
        Objects.requireNonNull(title);
        synchronized (this) {
            this.title = title;
        }
        changed();
        return this;
    }

    @Override
    public Window onClose(Runnable action) {
        this.onClose = action;
        return this;
    }

    @Override
    public Window onKey(KeyListener listener) {
        this.onKey = listener;
        return this;
    }

    public synchronized String getTitle() {
        return title;
    }

    @Override
    public WindowWidget getWindow() {
        return this;
    }

    public Display getDisplay() {
        return windows.getDisplay();
    }

    /**
     * Tells whether the plugin listens to keys of the window.
     *
     * @return true if there is a key listener
     */
    public boolean hasKeyListener() {
        return onKey != null;
    }

    /**
     * Reports a key to the plugin. Called on the UI thread.
     *
     * @param event key event
     * @return true if the plugin used the key
     */
    public boolean userKey(KeyEvent event) {
        KeyListener listener = onKey;
        return listener != null && Callbacks.get(this, () -> listener.keyChanged(event), false);
    }

    /**
     * Tells the plugin that the window lost the focus or closed, so releases of held keys will not come. Called on the UI
     * thread.
     */
    public void userFocusLost() {
        KeyListener listener = onKey;
        if (listener != null) {
            Callbacks.run(this, listener::focusLost);
        }
    }

    /**
     * Tells the plugin that the window was closed. Called by the display on the UI thread, after the window disappeared.
     */
    public void closed() {
        call(onClose);
    }
}
