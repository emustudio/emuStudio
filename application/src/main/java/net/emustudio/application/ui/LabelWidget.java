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

import net.emustudio.emulib.ui.Label;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * A text which the user cannot edit.
 */
@ThreadSafe
public final class LabelWidget extends AbstractWidget<Label> implements Label {
    @GuardedBy("this")
    private String text;

    LabelWidget(AbstractWidget<?> parent, String text) {
        super(Objects.requireNonNull(parent));
        this.text = Objects.requireNonNull(text);
    }

    @Override
    public Label text(String text) {
        Objects.requireNonNull(text);
        synchronized (this) {
            this.text = text;
        }
        changed();
        return this;
    }

    public synchronized String getText() {
        return text;
    }
}
