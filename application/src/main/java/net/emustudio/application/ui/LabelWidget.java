/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
