/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.AnnotationListener;

import javax.swing.*;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Refreshes a view in the UI thread after annotations change. Many changes in a row, e.g. from a
 * compilation, cause one refresh.
 */
public final class AnnotationRefresh implements AnnotationListener {
    private final Runnable refresh;
    private final Executor uiThread;
    private final AtomicBoolean scheduled = new AtomicBoolean();

    public AnnotationRefresh(Runnable refresh) {
        this(refresh, SwingUtilities::invokeLater);
    }

    /**
     * @param refresh  refreshes the view
     * @param uiThread runs the refresh later in the UI thread
     */
    public AnnotationRefresh(Runnable refresh, Executor uiThread) {
        this.refresh = Objects.requireNonNull(refresh);
        this.uiThread = Objects.requireNonNull(uiThread);
    }

    @Override
    public void added(Annotation annotation) {
        schedule();
    }

    @Override
    public void removed(Annotation annotation) {
        schedule();
    }

    private void schedule() {
        if (scheduled.compareAndSet(false, true)) {
            uiThread.execute(() -> {
                scheduled.set(false);
                refresh.run();
            });
        }
    }
}
