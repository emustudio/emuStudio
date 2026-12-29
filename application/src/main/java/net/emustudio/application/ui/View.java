/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

/**
 * The drawn form of a widget, made by a {@link Display} while the window is open. A widget has at most one view.
 */
public interface View {

    /**
     * Tells that the widget changed. The view reads the widget again later, on the UI thread. Any thread can call it; it
     * must not wait.
     */
    void invalidate();

    /**
     * Moves the keyboard focus to the widget. Any thread can call it; it must not wait.
     */
    void focus();
}
