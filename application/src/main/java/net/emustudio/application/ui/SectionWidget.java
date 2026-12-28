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
