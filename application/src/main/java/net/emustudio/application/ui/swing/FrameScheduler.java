/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
    private final Queue<Runnable> actions = new ConcurrentLinkedQueue<>();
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

    /**
     * Runs an action after the changes made so far are drawn. Any thread can call it.
     *
     * @param action action
     */
    void afterChanges(Runnable action) {
        actions.add(action);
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
        int actionCount = actions.size();
        int count = changed.size();
        SwingView<?> view;
        while (count-- > 0 && (view = changed.poll()) != null) {
            view.refresh();
        }
        Runnable action;
        while (actionCount-- > 0 && (action = actions.poll()) != null) {
            action.run();
        }
        if (!changed.isEmpty() && scheduled.compareAndSet(false, true)) {
            SwingUtilities.invokeLater(this::schedule);
        }
    }
}
