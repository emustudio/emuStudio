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

import com.googlecode.lanterna.gui2.AsynchronousTextGUIThread;
import com.googlecode.lanterna.gui2.MultiWindowTextGUI;
import com.googlecode.lanterna.gui2.SeparateTextGUIThread;
import com.googlecode.lanterna.gui2.TextGUIThread;
import com.googlecode.lanterna.gui2.Window;
import com.googlecode.lanterna.gui2.WindowBasedTextGUI;
import com.googlecode.lanterna.screen.Screen;
import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.WindowWidget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Shows windows in a text terminal, by Lanterna. All windows are drawn by one UI thread; F12 switches between them.
 * Terminals cannot show pixels.
 */
public final class TerminalDisplay implements Display {
    private static final Logger LOGGER = LoggerFactory.getLogger(TerminalDisplay.class);
    private static final long POLL_MILLIS = 100;

    private final Screen screen;
    private final MultiWindowTextGUI gui;
    private final AsynchronousTextGUIThread thread;
    private final TerminalScheduler scheduler;
    private final Map<WindowWidget, TerminalWindow> windows = new HashMap<>();
    private volatile WindowWidget main;
    private TerminalWindow active; // UI thread only
    private boolean stopped;

    /**
     * Starts the UI thread.
     *
     * @param screen started screen; it is stopped by {@link #stop()}
     */
    public TerminalDisplay(Screen screen) {
        this.screen = Objects.requireNonNull(screen);
        this.gui = new MultiWindowTextGUI(new SeparateTextGUIThread.Factory(), screen) {
            @Override
            public void updateScreen() throws IOException {
                checkActiveWindow();
                super.updateScreen();
            }
        };
        this.thread = (AsynchronousTextGUIThread) gui.getGUIThread();
        thread.setExceptionHandler(new TextGUIThread.ExceptionHandler() {
            @Override
            public boolean onIOException(IOException e) {
                LOGGER.error("The terminal failed", e);
                closeAll();
                return true;
            }

            @Override
            public boolean onRuntimeException(RuntimeException e) {
                LOGGER.error("Unexpected error in the terminal UI", e);
                return false;
            }
        });
        this.scheduler = new TerminalScheduler(action -> {
            try {
                thread.invokeLater(action);
            } catch (IllegalStateException e) {
                // The UI stopped
            }
        });
        scheduler.afterFrame(() -> windows.values().forEach(TerminalWindow::refreshChrome));
        thread.start();
    }

    @Override
    public boolean canShowWindows() {
        return true;
    }

    @Override
    public boolean canShowPixels() {
        return false;
    }

    /**
     * Shows the main window, which fills the terminal and is not closed by Escape.
     *
     * @param window main window
     */
    public void showMain(WindowWidget window) {
        main = window;
        window.show();
    }

    @Override
    public void show(WindowWidget window) {
        onUI(() -> {
            if (!window.isOpen()) {
                return;
            }
            TerminalWindow open = windows.get(window);
            if (open != null) {
                gui.setActiveWindow(open);
                return;
            }
            TerminalWindow terminalWindow = new TerminalWindow(window, scheduler, window == main, this::switchWindow);
            windows.put(window, terminalWindow);
            try {
                terminalWindow.start();
                gui.addWindow(terminalWindow);
                gui.setActiveWindow(terminalWindow);
            } catch (RuntimeException e) {
                LOGGER.error("Could not show window \"{}\"", window.getTitle(), e);
                window.close();
            }
        }, false);
    }

    @Override
    public void close(WindowWidget window) {
        onUI(() -> {
            TerminalWindow terminalWindow = windows.remove(window);
            if (terminalWindow == null) {
                return;
            }
            if (active == terminalWindow) {
                active = null;
            }
            terminalWindow.closeNow();
            window.closed();
        }, true);
    }

    @Override
    public void sync() {
        call(() -> null, null);
    }

    /**
     * Returns the text UI, for dialogs. Use it on the UI thread.
     *
     * @return text UI
     */
    public WindowBasedTextGUI getTextGUI() {
        return gui;
    }

    public boolean isUIThread() {
        return Thread.currentThread() == thread.getThread();
    }

    /**
     * Tells whether the UI thread runs. It stops by {@link #stop()}, or when the terminal input ends.
     *
     * @return true if the UI runs
     */
    public boolean isRunning() {
        return thread.getState() == AsynchronousTextGUIThread.State.STARTED;
    }

    /**
     * Stops the UI thread and gives the terminal back. Windows should be closed before.
     */
    public void stop() {
        if (isUIThread()) {
            throw new IllegalStateException("The display cannot be stopped from its own thread");
        }
        synchronized (this) {
            if (stopped) {
                return;
            }
            stopped = true;
        }
        scheduler.stop();
        thread.stop();
        try {
            if (thread.getThread().isAlive()) {
                thread.waitForStop(5, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            screen.stopScreen();
        } catch (IOException e) {
            LOGGER.warn("Could not restore the terminal", e);
        }
    }

    /**
     * Runs an action on the UI thread and waits for its result. On the UI thread it runs at once.
     *
     * @param action   action
     * @param stopped  result if the UI does not run
     * @param <T>      type of the result
     * @return result of the action
     */
    <T> T call(Supplier<T> action, T stopped) {
        if (isUIThread()) {
            return action.get();
        }
        CompletableFuture<T> result = new CompletableFuture<>();
        try {
            thread.invokeLater(() -> {
                try {
                    result.complete(action.get());
                } catch (RuntimeException | Error e) {
                    result.completeExceptionally(e);
                }
            });
        } catch (IllegalStateException e) {
            return stopped;
        }
        while (true) {
            try {
                return result.get(POLL_MILLIS, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                if (!isRunning() && !result.isDone()) {
                    return stopped;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return stopped;
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof RuntimeException) {
                    throw (RuntimeException) cause;
                }
                throw (Error) cause;
            }
        }
    }

    private void onUI(Runnable action, boolean whenStopped) {
        if (isUIThread()) {
            action.run();
            return;
        }
        try {
            thread.invokeLater(action);
        } catch (IllegalStateException e) {
            if (whenStopped) {
                action.run();
            }
        }
    }

    /**
     * Lanterna does not tell when another window becomes active, so it is checked before each drawing.
     */
    private void checkActiveWindow() {
        Window now = gui.getActiveWindow();
        TerminalWindow previous = active;
        if (now != previous) {
            active = (now instanceof TerminalWindow) ? (TerminalWindow) now : null;
            if (previous != null) {
                previous.deactivated();
            }
        }
    }

    private void switchWindow() {
        gui.cycleActiveWindow(false);
    }

    private void closeAll() {
        new ArrayList<>(windows.keySet()).forEach(WindowWidget::close);
    }
}
