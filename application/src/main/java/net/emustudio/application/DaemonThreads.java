/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application;

import java.util.concurrent.ThreadFactory;

/**
 * Creates threads for executors which do not keep the application running.
 */
public final class DaemonThreads {

    private DaemonThreads() {
    }

    /**
     * @param name name of each thread
     * @return factory of daemon threads
     */
    public static ThreadFactory named(String name) {
        return runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        };
    }
}
