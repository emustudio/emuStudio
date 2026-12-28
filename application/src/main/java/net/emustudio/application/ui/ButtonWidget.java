/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
    @GuardedBy("this")
    private boolean primary;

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

    public synchronized boolean isPrimary() {
        return primary;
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
