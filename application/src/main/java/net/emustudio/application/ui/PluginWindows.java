/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Window;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Windows of the plugins of one computer. It knows which of them are open, so that they can be closed together with the
 * computer.
 */
@ThreadSafe
public class PluginWindows implements GUI {
    private final Display display;

    @GuardedBy("this")
    private final Set<WindowWidget> open = new HashSet<>();
    @GuardedBy("this")
    private boolean closed;

    /**
     * @param display display which draws the windows
     */
    public PluginWindows(Display display) {
        this.display = Objects.requireNonNull(display);
    }

    @Override
    public Window window(String title) {
        return new WindowWidget(this, title);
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

    synchronized boolean opening(WindowWidget window) {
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
