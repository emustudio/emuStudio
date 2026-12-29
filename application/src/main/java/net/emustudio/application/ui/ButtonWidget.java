/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Key;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.net.URL;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * A button.
 */
@ThreadSafe
public final class ButtonWidget extends AbstractWidget<Button> implements Button {
    private final Runnable action;
    private volatile Consumer<Boolean> onPress;

    @GuardedBy("this")
    private String text;
    @GuardedBy("this")
    private URL icon;
    @GuardedBy("this")
    private Key shortcut;
    @GuardedBy("this")
    private boolean primary;
    @GuardedBy("this")
    private boolean pressed;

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

    @Override
    public Button primary() {
        synchronized (this) {
            this.primary = true;
        }
        changed();
        return this;
    }

    @Override
    public Button pressed(boolean pressed) {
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
    public Button onPress(Consumer<Boolean> action) {
        this.onPress = action;
        return this;
    }

    public synchronized boolean isPrimary() {
        return primary;
    }

    /**
     * @return true if the program wants the button to look pressed
     */
    public synchronized boolean isPressed() {
        return pressed;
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

    /**
     * The user pressed the button in an interface which does not know how long it is held.
     */
    public void userClicked() {
        userHeld(true);
        userPressed();
        userHeld(false);
    }

    /**
     * The user started or stopped holding the button.
     *
     * @param down true if the button is held
     */
    public void userHeld(boolean down) {
        Consumer<Boolean> current = onPress;
        if (current != null) {
            call(() -> current.accept(down));
        }
    }
}
