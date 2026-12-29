/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

/**
 * Draws windows, e.g. with Swing or in a terminal. It has one UI thread, which runs all callbacks of the windows.
 */
public interface Display {

    /**
     * A display for automation without a graphical interface. Windows can be described, but they are never shown.
     */
    Display NONE = new Display() {
        @Override
        public boolean canShowWindows() {
            return false;
        }

        @Override
        public boolean canShowComponents() {
            return false;
        }

        @Override
        public boolean isUIThread() {
            return false;
        }

        @Override
        public void show(WindowWidget window) {
        }

        @Override
        public void close(WindowWidget window) {
        }

        @Override
        public void sync() {
        }
    };

    /**
     * Tells whether windows can be shown.
     *
     * @return true if {@link #show(WindowWidget)} shows something
     */
    boolean canShowWindows();

    /**
     * Tells whether Swing components can be shown.
     *
     * @return true for a graphical display
     */
    boolean canShowComponents();

    /**
     * Tells whether the current thread is the UI thread.
     *
     * @return true on the UI thread
     */
    boolean isUIThread();

    /**
     * Opens a window, or brings it to the front. Any thread can call it.
     * <p>
     * It does not wait, with one exception: if the UI thread opens a {@link WindowWidget#isModal() modal} window, it
     * handles other events here until the window is closed.
     *
     * @param window window
     */
    void show(WindowWidget window);

    /**
     * Closes a window and then calls {@link WindowWidget#closed()} on the UI thread. Any thread can call it; it does not
     * wait.
     *
     * @param window window
     */
    void close(WindowWidget window);

    /**
     * Waits until the UI thread has processed all earlier {@link #show(WindowWidget)} and {@link #close(WindowWidget)}
     * calls. It returns at once when called on the UI thread.
     */
    void sync();
}
