/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.application.settings.WindowOptions;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.Window;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * A window or a dialog. Its widgets are below each other.
 */
@ThreadSafe
public final class WindowWidget extends AbstractContainer<Window> implements Window {
    private final PluginWindows windows;
    private final boolean modal;
    private final WindowOptions options;
    private volatile Runnable onClose;
    private volatile KeyListener onKey;
    private volatile Consumer<Boolean> onFocus;

    @GuardedBy("this")
    private String title;
    @GuardedBy("this")
    private boolean closable = true;
    @GuardedBy("this")
    private String dockGroup;

    WindowWidget(PluginWindows windows, String title, boolean modal, WindowOptions options) {
        super(null);
        this.modal = modal;
        this.options = options;
        this.windows = Objects.requireNonNull(windows);
        this.title = Objects.requireNonNull(title);
    }

    @Override
    public void show() {
        if (windows.opening(this)) {
            getDisplay().show(this);
            if (modal && !getDisplay().isUIThread()) {
                windows.awaitClosed(this);
            }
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
    public Window closable(boolean closable) {
        synchronized (this) {
            this.closable = closable;
        }
        return this;
    }

    @Override
    public Window dock(String group) {
        Objects.requireNonNull(group);
        synchronized (this) {
            this.dockGroup = group;
        }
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

    @Override
    public Window onFocus(Consumer<Boolean> action) {
        this.onFocus = action;
        return this;
    }

    /**
     * Tells whether the window blocks other windows.
     *
     * @return true for a dialog
     */
    public boolean isModal() {
        return modal;
    }

    /**
     * @return options which the user can change; empty if the window has none, as windows of emuStudio
     */
    public Optional<WindowOptions> getOptions() {
        return Optional.ofNullable(options);
    }

    /**
     * Tells whether this window docks to the other one.
     *
     * @param other other window
     * @return true if both of them are in the same group
     */
    public boolean docksTo(WindowWidget other) {
        String group = getDockGroup();
        return group != null && !modal && !other.modal && windows == other.windows && group.equals(other.getDockGroup());
    }

    private synchronized String getDockGroup() {
        return dockGroup;
    }

    /**
     * The user wants to close the window.
     */
    public void userClose() {
        boolean allowed;
        synchronized (this) {
            allowed = closable;
        }
        if (allowed) {
            close();
        }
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
     * Tells the plugin that the window got the focus. Called on the UI thread.
     */
    public void userFocusGained() {
        focusChanged(true);
    }

    /**
     * Tells the plugin that the window lost the focus or closed, so releases of held keys will not come. Called on the UI
     * thread.
     */
    public void userFocusLost() {
        focusChanged(false);
    }

    private void focusChanged(boolean focused) {
        Consumer<Boolean> action = onFocus;
        if (action != null) {
            call(() -> action.accept(focused));
        }
    }

    /**
     * Tells the plugin that the window was closed. Called by the display on the UI thread, after the window disappeared.
     */
    public void closed() {
        call(onClose);
    }
}
