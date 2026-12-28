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

import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Key;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.net.URL;
import java.util.Objects;

/**
 * A button.
 */
@ThreadSafe
public final class ButtonWidget extends AbstractWidget<Button> implements Button {
    private final Runnable action;

    @GuardedBy("this")
    private String text;
    @GuardedBy("this")
    private URL icon;
    @GuardedBy("this")
    private Key shortcut;

    ButtonWidget(AbstractWidget<?> parent, String text, Runnable action) {
        super(Objects.requireNonNull(parent));
        this.text = ToggleWidget.requireText(text);
        this.action = Objects.requireNonNull(action);
    }

    @Override
    public Button text(String text) {
        ToggleWidget.requireText(text);
        synchronized (this) {
            this.text = text;
        }
        changed();
        return this;
    }

    @Override
    public Button icon(URL image) {
        synchronized (this) {
            this.icon = image;
        }
        changed();
        return this;
    }

    @Override
    public Button shortcut(Key key) {
        synchronized (this) {
            this.shortcut = key;
        }
        changed();
        return this;
    }

    public synchronized String getText() {
        return text;
    }

    /**
     * @return icon; null for none
     */
    public synchronized URL getIcon() {
        return icon;
    }

    /**
     * @return shortcut; null for none
     */
    public synchronized Key getShortcut() {
        return shortcut;
    }

    /**
     * Tells whether the button is in a toolbar.
     *
     * @return true in a toolbar
     */
    public boolean isInToolbar() {
        return getParent() instanceof ToolbarWidget;
    }

    /**
     * The user pressed the button.
     */
    public void userPressed() {
        call(action);
    }
}
