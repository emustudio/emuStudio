/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.jcip.annotations.Immutable;

import java.net.URL;
import java.util.Objects;

/**
 * A picture with an area for the content of a screen.
 */
@Immutable
public final class ScreenBackground {
    public final URL image;
    public final int x;
    public final int y;
    public final int width;
    public final int height;

    ScreenBackground(URL image, int x, int y, int width, int height) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("The area for the screen needs at least 1 pixel");
        }
        this.image = Objects.requireNonNull(image);
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }
}
