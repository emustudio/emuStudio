/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Shows windows in a text terminal, by Lanterna. All windows are drawn by one UI thread; F12 switches between them.
 * Pixel screens are shown as {@link AsciiArt}.
 */
public final class TerminalDisplay implements Display {
    private static final Logger LOGGER = LoggerFactory.getLogger(TerminalDisplay.class);
    private static final long POLL_MILLIS = 100;

    private final Screen screen;
    private final MultiWindowTextGUI gui;
    private final AsynchronousTextGUIThread thread;
    private final TerminalScheduler scheduler;
    private final Map<WindowWidget, TerminalWindow> windows = new HashMap<>();
    private final CountDownLatch started = new CountDownLatch(1);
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
                awaitStarted();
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
                LOGGER.debug("Action is ignored, the terminal UI stopped", e);
            }
        });
        scheduler.afterFrame(() -> windows.values().forEach(TerminalWindow::refreshChrome));
        thread.start();
        started.countDown();
    }

    @Override
    public boolean canShowWindows() {
        return true;
    }

    @Override
    public boolean canShowComponents() {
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
                if (window.isModal()) {
                    terminalWindow.waitUntilClosed(); // it draws and handles keys meanwhile
                }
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

    /**
     * Runs an action later in the UI thread. The action is ignored if the display is stopped.
     *
     * @param action action
     */
    public void invokeLater(Runnable action) {
        try {
            thread.invokeLater(action);
        } catch (IllegalStateException e) {
            LOGGER.debug("Action is ignored, the terminal is closed", e);
        }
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

    @Override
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
     * Lanterna marks the UI thread as started only after it starts it. If the thread draws the first frame sooner, it
     * believes that it was stopped, and ends. So the first frame waits.
     */
    private void awaitStarted() {
        try {
            started.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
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
            if (active != null) {
                active.activated();
            }
        }
    }

    private void switchWindow() {
        if (active == null || !active.getWidget().isModal()) {
            gui.cycleActiveWindow(false);
        }
    }

    private void closeAll() {
        new ArrayList<>(windows.keySet()).forEach(WindowWidget::close);
    }
}
