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
package net.emustudio.application.ui.terminal;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Collects changed views and refreshes them on the UI thread, at most 60 times a second. It also runs delayed actions
 * on the UI thread.
 */
final class TerminalScheduler {
    static final long FRAME_NANOS = TimeUnit.SECONDS.toNanos(1) / 60;

    private final Queue<TerminalView<?>> changed = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean scheduled = new AtomicBoolean();
    private final Executor ui;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "emuStudio terminal timer");
        thread.setDaemon(true);
        return thread;
    });
    private volatile Runnable afterFrame;
    private volatile long lastFrame = System.nanoTime() - FRAME_NANOS;

    /**
     * @param ui runs actions on the UI thread; it ignores them after the UI stopped
     */
    TerminalScheduler(Executor ui) {
        this.ui = ui;
    }

    /**
     * Runs an action on the UI thread. Any thread can call it.
     *
     * @param action action
     */
    void later(Runnable action) {
        ui.execute(action);
    }

    /**
     * Runs an action on the UI thread after a delay. Any thread can call it.
     *
     * @param action action
     * @param millis delay
     * @return the planned action, which can be cancelled; null after {@link #stop()}
     */
    ScheduledFuture<?> later(Runnable action, long millis) {
        try {
            return timer.schedule(() -> ui.execute(action), millis, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            return null;
        }
    }

    /**
     * Refreshes the view in the next frame. Any thread can call it.
     *
     * @param view changed view
     */
    void add(TerminalView<?> view) {
        changed.add(view);
        if (scheduled.compareAndSet(false, true)) {
            schedule();
        }
    }

    /**
     * Sets an action which runs on the UI thread after the views of a frame were refreshed.
     *
     * @param action action; null for none
     */
    void afterFrame(Runnable action) {
        this.afterFrame = action;
    }

    void stop() {
        timer.shutdownNow();
    }

    private void schedule() {
        long wait = lastFrame + FRAME_NANOS - System.nanoTime();
        if (wait <= 0) {
            ui.execute(this::frame);
        } else {
            try {
                timer.schedule(() -> ui.execute(this::frame), wait, TimeUnit.NANOSECONDS);
            } catch (RejectedExecutionException e) {
                // The display stopped
            }
        }
    }

    private void frame() {
        scheduled.set(false);
        lastFrame = System.nanoTime();
        int count = changed.size();
        TerminalView<?> view;
        while (count-- > 0 && (view = changed.poll()) != null) {
            view.refresh();
        }
        Runnable action = afterFrame;
        if (action != null) {
            action.run();
        }
        if (!changed.isEmpty() && scheduled.compareAndSet(false, true)) {
            schedule();
        }
    }
}
