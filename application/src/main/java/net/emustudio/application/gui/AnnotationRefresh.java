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
