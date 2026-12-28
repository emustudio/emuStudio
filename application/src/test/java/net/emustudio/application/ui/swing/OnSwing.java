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
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.fail;

/**
 * Runs test code on the Swing thread.
 */
final class OnSwing {
    private static final long TIMEOUT_MILLIS = 5000;

    private OnSwing() {
    }

    static <T> T call(Callable<T> code) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Exception> failure = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                result.set(code.call());
            } catch (Exception e) {
                failure.set(e);
            }
        });
        if (failure.get() != null) {
            throw failure.get();
        }
        return result.get();
    }

    static void run(Runnable code) throws Exception {
        SwingUtilities.invokeAndWait(code);
    }

    /**
     * Waits until the condition, checked on the Swing thread, holds; e.g. until the next frame is drawn.
     */
    static void await(String what, BooleanSupplier condition) throws Exception {
        long end = System.currentTimeMillis() + TIMEOUT_MILLIS;
        while (!call(condition::getAsBoolean)) {
            if (System.currentTimeMillis() > end) {
                fail("Timed out waiting: " + what);
            }
            Thread.sleep(10);
        }
    }

    static <T extends Component> List<T> find(Container root, Class<T> type) {
        List<T> found = new ArrayList<>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) {
                found.add(type.cast(child));
            }
            if (child instanceof Container) {
                found.addAll(find((Container) child, type));
            }
        }
        return found;
    }

    static <T extends Component> T findOne(Container root, Class<T> type) {
        List<T> found = find(root, type);
        if (found.size() != 1) {
            fail("Expected one " + type.getSimpleName() + ", found " + found.size());
        }
        return found.get(0);
    }
}
