/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.framework;

import javax.swing.SwingUtilities;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.Supplier;

public final class SwingEdt {
    private SwingEdt() {
    }

    /**
     * Run the action now when on the event dispatch thread; otherwise queue it without waiting.
     */
    public static void later(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) action.run();
        else SwingUtilities.invokeLater(action);
    }

    public static void run(Runnable action) {
        call(() -> {
            action.run();
            return null;
        });
    }

    public static <T> T call(Supplier<T> action) {
        if (SwingUtilities.isEventDispatchThread()) {
            return action.get();
        }
        FutureTask<T> task = new FutureTask<>(action::get);
        SwingUtilities.invokeLater(task);
        try {
            return task.get();
        } catch (InterruptedException e) {
            task.cancel(false);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted waiting for the Swing event dispatch thread", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("Swing action failed", e);
        }
    }
}
