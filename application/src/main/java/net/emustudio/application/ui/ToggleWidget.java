/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
    private final boolean button;
    private volatile Consumer<Boolean> onChange;

    @GuardedBy("this")
    private boolean on;
    @GuardedBy("this")
    private boolean pressed;
    @GuardedBy("this")
    private URL offIcon;
    @GuardedBy("this")
    private URL onIcon;
    @GuardedBy("this")
    private Key shortcut;

    ToggleWidget(AbstractWidget<?> parent, String text, boolean button) {
        super(Objects.requireNonNull(parent));
        this.text = Objects.requireNonNull(text);
        this.button = button;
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
    public Toggle pressed(boolean pressed) {
        synchronized (this) {
            if (this.pressed == pressed) {
                return this; // the host repeats held keys
            }
            this.pressed = pressed;
        }
        changed();
        return this;
    }

    @Override
    public Toggle icon(URL image) {
        return icon(image, image);
    }

    @Override
    public Toggle icon(URL off, URL on) {
        synchronized (this) {
            this.offIcon = off;
            this.onIcon = on;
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
     * @return true if the program wants the toggle to look as if it was on
     */
    public synchronized boolean isPressed() {
        return pressed && button;
    }

    /**
     * @return true if the toggle should look as if it was on
     */
    public synchronized boolean isShownOn() {
        return on || (pressed && button);
    }

    /**
     * @param on state of the toggle
     * @return icon of the state; null for none
     */
    public synchronized URL getIcon(boolean on) {
        return on ? onIcon : offIcon;
    }

    /**
     * @return shortcut; null for none
     */
    public synchronized Key getShortcut() {
        return shortcut;
    }

    /**
     * Tells whether the toggle looks like a button.
     *
     * @return true for a button, false for a check box
     */
    public boolean isButton() {
        return button;
    }

    /**
     * Tells whether the toggle is in a toolbar.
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
