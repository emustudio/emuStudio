/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.AnnotationListener;

import javax.swing.*;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Refreshes a view in the event dispatch thread after annotations change. Many changes in a row, e.g. from a
 * compilation, cause one refresh.
 */
public final class AnnotationRefresh implements AnnotationListener {
    private final Runnable refresh;
    private final AtomicBoolean scheduled = new AtomicBoolean();

    public AnnotationRefresh(Runnable refresh) {
        this.refresh = Objects.requireNonNull(refresh);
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
            SwingUtilities.invokeLater(() -> {
                scheduled.set(false);
                refresh.run();
            });
        }
    }
}
