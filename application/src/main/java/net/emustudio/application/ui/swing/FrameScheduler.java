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

import javax.swing.*;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Collects changed views and refreshes them on the Swing thread, at most 60 times a second.
 */
final class FrameScheduler {
    static final long FRAME_NANOS = TimeUnit.SECONDS.toNanos(1) / 60;

    private final Queue<SwingView<?>> changed = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean scheduled = new AtomicBoolean();
    private final Timer timer;
    private long lastFrame = System.nanoTime() - FRAME_NANOS;

    FrameScheduler() {
        timer = new Timer(0, e -> frame());
        timer.setRepeats(false);
    }

    /**
     * Refreshes the view in the next frame. Any thread can call it.
     *
     * @param view changed view
     */
    void add(SwingView<?> view) {
        changed.add(view);
        if (scheduled.compareAndSet(false, true)) {
            SwingUtilities.invokeLater(this::schedule);
        }
    }

    private void schedule() {
        long wait = lastFrame + FRAME_NANOS - System.nanoTime();
        if (wait <= 0) {
            frame();
        } else {
            timer.setInitialDelay((int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(wait)));
            timer.restart();
        }
    }

    private void frame() {
        scheduled.set(false);
        lastFrame = System.nanoTime();
        int count = changed.size();
        SwingView<?> view;
        while (count-- > 0 && (view = changed.poll()) != null) {
            view.refresh();
        }
        if (!changed.isEmpty() && scheduled.compareAndSet(false, true)) {
            SwingUtilities.invokeLater(this::schedule);
        }
    }
}
