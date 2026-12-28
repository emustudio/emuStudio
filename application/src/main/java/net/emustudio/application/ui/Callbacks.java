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
package net.emustudio.application.ui;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Supplier;

/**
 * Calls plugin code from the UI thread. A failure is logged, so that the window goes on.
 */
public final class Callbacks {
    private static final Logger LOGGER = LoggerFactory.getLogger(Callbacks.class);

    private Callbacks() {
    }

    /**
     * Runs plugin code.
     *
     * @param window   window of the widget, for the log
     * @param callback plugin code; nothing happens if it is null
     */
    public static void run(WindowWidget window, Runnable callback) {
        if (callback == null) {
            return;
        }
        try {
            callback.run();
        } catch (RuntimeException | LinkageError e) {
            failed(window, e);
        }
    }

    /**
     * Gets a value from plugin code.
     *
     * @param window   window of the widget, for the log
     * @param callback plugin code
     * @param fallback value used if the plugin code fails
     * @param <T>      type of the value
     * @return value from the plugin, or the fallback
     */
    public static <T> T get(WindowWidget window, Supplier<T> callback, T fallback) {
        try {
            T value = callback.get();
            return (value == null) ? fallback : value;
        } catch (RuntimeException | LinkageError e) {
            failed(window, e);
            return fallback;
        }
    }

    /**
     * Logs a failure of plugin code.
     *
     * @param window window of the widget
     * @param e      failure
     */
    public static void failed(WindowWidget window, Throwable e) {
        LOGGER.error("Plugin window \"{}\" failed", window.getTitle(), e);
    }
}
