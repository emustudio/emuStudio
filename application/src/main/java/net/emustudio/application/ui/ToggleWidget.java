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

import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Toggle;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.net.URL;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * A switch with two states.
 */
@ThreadSafe
public final class ToggleWidget extends AbstractWidget<Toggle> implements Toggle {
    private final String text;
    private volatile Consumer<Boolean> onChange;

    @GuardedBy("this")
    private boolean on;
    @GuardedBy("this")
    private URL icon;
    @GuardedBy("this")
    private Key shortcut;

    ToggleWidget(AbstractWidget<?> parent, String text) {
        super(Objects.requireNonNull(parent));
        this.text = Objects.requireNonNull(text);
    }

    static String requireText(String text) {
        if (text.isEmpty()) {
            throw new IllegalArgumentException("The text must not be empty");
        }
        return text;
    }

    @Override
    public Toggle on(boolean on) {
        synchronized (this) {
            this.on = on;
        }
        changed();
        return this;
    }

    @Override
    public synchronized boolean isOn() {
        return on;
    }

    @Override
    public Toggle icon(URL image) {
        synchronized (this) {
            this.icon = image;
        }
        changed();
        return this;
    }

    @Override
    public Toggle shortcut(Key key) {
        synchronized (this) {
            this.shortcut = key;
        }
        changed();
        return this;
    }

    @Override
    public Toggle onChange(Consumer<Boolean> action) {
        this.onChange = action;
        return this;
    }

    public String getText() {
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
     * Tells whether the toggle is in a toolbar, where it looks like a button.
     *
     * @return true in a toolbar
     */
    public boolean isInToolbar() {
        return getParent() instanceof ToolbarWidget;
    }

    /**
     * The user switched the toggle.
     *
     * @param on new state
     */
    public void userChanged(boolean on) {
        synchronized (this) {
            if (this.on == on) {
                return;
            }
            this.on = on;
        }
        Consumer<Boolean> action = onChange;
        if (action != null) {
            call(() -> action.accept(on));
        }
    }
}
