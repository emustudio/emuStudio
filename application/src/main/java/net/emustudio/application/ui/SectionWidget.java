/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Section;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * A column with a title.
 */
@ThreadSafe
public final class SectionWidget extends AbstractContainer<Section> implements Section {
    @GuardedBy("this")
    private String title;

    SectionWidget(AbstractWidget<?> parent, String title) {
        super(Objects.requireNonNull(parent));
        this.title = Objects.requireNonNull(title);
    }

    @Override
    public Section title(String title) {
        Objects.requireNonNull(title);
        synchronized (this) {
            this.title = title;
        }
        changed();
        return this;
    }

    public synchronized String getTitle() {
        return title;
    }
}
