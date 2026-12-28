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

/**
 * Draws plugin windows, e.g. with Swing or in a terminal. It has one UI thread, which runs all callbacks of the windows.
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
        public boolean canShowPixels() {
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
     * Tells whether pixel screens can be shown.
     *
     * @return true for a graphical display
     */
    boolean canShowPixels();

    /**
     * Opens a window, or brings it to the front. Any thread can call it; it does not wait.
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
