/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.application.settings.WindowOptions;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Window;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Windows which are closed together, e.g. windows of the plugins of one computer, or windows of emuStudio itself.
 */
@ThreadSafe
public class PluginWindows implements GUI {
    private static final Logger LOGGER = LoggerFactory.getLogger(PluginWindows.class);

    private final Display display;
    private final boolean automation;

    @GuardedBy("this")
    private final Set<WindowWidget> open = new HashSet<>();
    @GuardedBy("this")
    private boolean closed;

    /**
     * @param display display which draws the windows
     */
    public PluginWindows(Display display) {
        this(display, false);
    }

    /**
     * @param display    display which draws the windows
     * @param automation true if there is no user who could close a dialog, so dialogs are not opened
     */
    public PluginWindows(Display display, boolean automation) {
        this.display = Objects.requireNonNull(display);
        this.automation = automation;
    }

    @Override
    public WindowWidget window(String title) {
        return new WindowWidget(this, title, false, null);
    }

    @Override
    public WindowWidget dialog(String title) {
        return new WindowWidget(this, title, true, null);
    }

    @Override
    public PanelWidget panel() {
        return new PanelWidget(window("Panel"), PanelWidget.Layout.COLUMN, 1);
    }

    /**
     * Returns windows of one plugin, which are closed together with these ones.
     *
     * @param options how to show windows of the plugin
     * @return GUI for the plugin
     */
    public GUI forPlugin(WindowOptions options) {
        Objects.requireNonNull(options);
        return new GUI() {
            @Override
            public Window window(String title) {
                return new WindowWidget(PluginWindows.this, title, false, options);
            }

            @Override
            public Window dialog(String title) {
                return PluginWindows.this.dialog(title);
            }

            @Override
            public Panel panel() {
                return PluginWindows.this.panel();
            }
        };
    }

    public Display getDisplay() {
        return display;
    }

    /**
     * Closes all open windows and waits until the display has closed them. Windows cannot be opened afterwards.
     */
    public void closeAll() {
        List<WindowWidget> toClose;
        synchronized (this) {
            closed = true;
            toClose = new ArrayList<>(open);
        }
        toClose.forEach(WindowWidget::close);
        display.sync();
    }

    /**
     * Waits until all windows are closed.
     *
     * @throws InterruptedException if the thread is interrupted while waiting
     */
    public synchronized void awaitClosed() throws InterruptedException {
        while (!open.isEmpty()) {
            wait();
        }
    }

    /**
     * Waits until a window is closed. If the thread is interrupted, the window is closed.
     */
    void awaitClosed(WindowWidget window) {
        try {
            synchronized (this) {
                while (open.contains(window)) {
                    wait();
                }
            }
        } catch (InterruptedException e) {
            window.close();
            Thread.currentThread().interrupt();
        }
        display.sync();
    }

    synchronized boolean opening(WindowWidget window) {
        if (automation && window.isModal()) {
            LOGGER.warn("Dialog \"{}\" is not opened in automation", window.getTitle());
            return false;
        }
        if (closed || !display.canShowWindows()) {
            return false;
        }
        open.add(window);
        return true;
    }

    synchronized boolean closing(WindowWidget window) {
        if (open.remove(window)) {
            notifyAll();
            return true;
        }
        return false;
    }

    synchronized boolean isOpen(WindowWidget window) {
        return open.contains(window);
    }
}
