/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Image;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.net.URL;
import java.util.Objects;

/**
 * A picture.
 */
@ThreadSafe
public final class ImageWidget extends AbstractWidget<Image> implements Image {
    @GuardedBy("this")
    private URL image;

    ImageWidget(AbstractWidget<?> parent, URL image) {
        super(Objects.requireNonNull(parent));
        this.image = Objects.requireNonNull(image);
    }

    @Override
    public Image image(URL image) {
        Objects.requireNonNull(image);
        synchronized (this) {
            this.image = image;
        }
        changed();
        return this;
    }

    public synchronized URL getImage() {
        return image;
    }
}
