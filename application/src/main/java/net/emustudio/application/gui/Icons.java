/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import java.net.URL;
import java.util.Objects;

/**
 * Pictures of buttons and dialogs.
 */
public final class Icons {

    private Icons() {
    }

    /**
     * Finds a picture.
     *
     * @param name file name of the picture
     * @return picture
     */
    public static URL icon(String name) {
        return Objects.requireNonNull(Icons.class.getResource("dialogs/" + name), name);
    }
}
