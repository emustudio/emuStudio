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
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.gui2.BasicWindow;
import com.googlecode.lanterna.gui2.Container;
import com.googlecode.lanterna.gui2.Direction;
import com.googlecode.lanterna.gui2.Interactable;
import com.googlecode.lanterna.gui2.Label;
import com.googlecode.lanterna.gui2.LinearLayout;
import com.googlecode.lanterna.gui2.Panel;
import com.googlecode.lanterna.gui2.Window;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import net.emustudio.application.ui.WindowWidget;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.Style;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ScheduledFuture;

/**
 * A window of the terminal. Its views are created when it opens and disposed when it closes.
 * <p>
 * Keys go first to a focused screen with a key listener, then to the focused widget if it uses the key, then to the
 * listener of the window, then to shortcuts of buttons, and at last they move the focus or close the window by Escape.
 * F12 is reserved for switching windows. A terminal does not tell when a key is released, so the release is generated
 * shortly after the last press.
 */
final class TerminalWindow extends BasicWindow {
    static final long RELEASE_MILLIS = 100;

    private final WindowWidget widget;
    private final TerminalScheduler scheduler;
    private final boolean main;
    private final Runnable switchWindow;
    private final ContainerView content;
    private final Label hint = new Label("");
    private boolean closing;

    private Object pressedTarget;
    private KeyEvent pressed;
    private ScheduledFuture<?> release;

    /**
     * @param widget       window widget
     * @param scheduler    scheduler of the display
     * @param main         true for the main window, which fills the terminal and is not closed by Escape
     * @param switchWindow switches to another window
     */
    TerminalWindow(WindowWidget widget, TerminalScheduler scheduler, boolean main, Runnable switchWindow) {
        super(widget.getTitle());
        this.widget = widget;
        this.scheduler = scheduler;
        this.main = main;
        this.switchWindow = switchWindow;
        this.content = new ContainerView(widget, scheduler);
        setCloseWindowWithEscape(false);
        setHints(main
                ? List.of(Window.Hint.FULL_SCREEN)
                : List.of(Window.Hint.CENTERED, Window.Hint.FIT_TERMINAL_WINDOW));

        Panel root = new Panel(new LinearLayout(Direction.VERTICAL).setSpacing(0));
        root.addComponent(content.component(), LinearLayout.createLayoutData(
                LinearLayout.Alignment.Fill, LinearLayout.GrowPolicy.CanGrow
        ));
        LabelView.apply(hint, java.util.Set.of(Style.MUTED));
        hint.setVisible(false);
        root.addComponent(hint, LinearLayout.createLayoutData(LinearLayout.Alignment.Fill));
        setComponent(root);
    }

    WindowWidget getWidget() {
        return widget;
    }

    /**
     * Shows the widgets. Called once on the UI thread.
     */
    void start() {
        content.start(null);
        refreshChrome();
    }

    /**
     * Shows the title and the hint of the focused widget. Focuses the first widget if nothing has the focus.
     */
    void refreshChrome() {
        Interactable focusedNow = getFocusedInteractable();
        if (focusedNow == null || focusedNow.getBasePane() != this) {
            Interactable first = ((Container) getComponent()).nextFocus(null);
            if (first != null) {
                setFocusedInteractable(first);
            }
        }
        String title = widget.getTitle();
        if (!title.equals(getTitle())) {
            setTitle(title);
        }
        TerminalView<?> focused = focusedView();
        String text = (focused == null) ? "" : focused.hint();
        int newLine = text.indexOf('\n');
        if (newLine >= 0) {
            text = text.substring(0, newLine);
        }
        if (!text.equals(hint.getText())) {
            hint.setText(text);
        }
        if (hint.isVisible() == text.isEmpty()) {
            hint.setVisible(!text.isEmpty());
        }
    }

    /**
     * Closes the window, after the display forgot it.
     */
    void closeNow() {
        closing = true;
        releaseNow();
        content.dispose();
        widget.userFocusLost();
        super.close();
    }

    /**
     * Called when another window or dialog became active.
     */
    void deactivated() {
        releaseNow();
        TerminalView<?> focused = focusedView();
        if (focused instanceof TextScreenView) {
            ((TextScreenView) focused).focusLost();
        }
        widget.userFocusLost();
    }

    @Override
    protected void setFocusedInteractable(Interactable toFocus, Interactable.FocusChangeDirection direction) {
        if (toFocus != getFocusedInteractable()) {
            releaseNow();
        }
        super.setFocusedInteractable(toFocus, direction);
    }

    /**
     * Lanterna closes windows when the input ends; the widget must know it.
     */
    @Override
    public void close() {
        if (closing) {
            super.close();
        } else {
            widget.close();
        }
    }

    @Override
    public boolean handleInput(KeyStroke key) {
        try {
            return handle(key);
        } finally {
            refreshChrome();
        }
    }

    private boolean handle(KeyStroke key) {
        if (key.getKeyType() == KeyType.F12 && !key.isCtrlDown() && !key.isAltDown() && !key.isShiftDown()) {
            switchWindow.run();
            return true;
        }
        Optional<KeyEvent> event = TerminalKeys.toEvent(key, true);
        TerminalView<?> focused = focusedView();
        if (focused instanceof TextScreenView && ((TextScreenView) focused).hasKeyListener()) {
            if (event.isPresent() && press(focused, event.get())) {
                return true;
            }
        } else if (focused != null && focused.usesKey(key)) {
            return super.handleInput(key);
        }
        if (event.isPresent() && widget.hasKeyListener() && press(widget, event.get())) {
            return true;
        }
        if (event.isPresent() && shortcut(event.get().getKey())) {
            return true;
        }
        if (super.handleInput(key)) {
            return true;
        }
        if (key.getKeyType() == KeyType.Escape && !main) {
            widget.close();
            return true;
        }
        return false;
    }

    /**
     * Gives a pressed key to a target, and releases it later.
     */
    private boolean press(Object target, KeyEvent event) {
        if (pressed != null && (target != pressedTarget || !pressed.getKey().equals(event.getKey()))) {
            releaseNow();
        }
        if (!send(target, event)) {
            return false;
        }
        pressedTarget = target;
        pressed = event;
        if (release != null) {
            release.cancel(false);
        }
        release = scheduler.later(this::releaseNow, RELEASE_MILLIS);
        return true;
    }

    private void releaseNow() {
        if (release != null) {
            release.cancel(false);
            release = null;
        }
        if (pressed != null) {
            KeyEvent released = new KeyEvent(pressed.getKey(), pressed.getCharacter(), false);
            Object target = pressedTarget;
            pressed = null;
            pressedTarget = null;
            send(target, released);
        }
    }

    private static boolean send(Object target, KeyEvent event) {
        if (target instanceof TextScreenView) {
            TextScreenView screen = (TextScreenView) target;
            return !screen.isDisposed() && screen.keyChanged(event);
        }
        return ((WindowWidget) target).userKey(event);
    }

    /**
     * Presses a button, or switches a toggle, which has the key as its shortcut.
     */
    private boolean shortcut(Key key) {
        Deque<TerminalView<?>> views = new ArrayDeque<>(List.of(content));
        while (!views.isEmpty()) {
            TerminalView<?> view = views.pop();
            if (!view.isShownVisible() || view.component().getBasePane() != this) {
                continue;
            }
            if (view instanceof ButtonView && view.isShownEnabled()) {
                ButtonView button = (ButtonView) view;
                if (key.equals(button.widget.getShortcut())) {
                    button.widget.userPressed();
                    return true;
                }
            } else if (view instanceof ToggleView && view.isShownEnabled()) {
                ToggleView toggle = (ToggleView) view;
                if (key.equals(toggle.widget.getShortcut())) {
                    toggle.widget.userChanged(!toggle.widget.isOn());
                    toggle.refresh();
                    return true;
                }
            }
            views.addAll(view.children());
        }
        return false;
    }

    /**
     * Returns the view whose component has the focus.
     *
     * @return view; null if nothing has the focus
     */
    TerminalView<?> focusedView() {
        Interactable focused = getFocusedInteractable();
        if (focused == null) {
            return null;
        }
        Deque<TerminalView<?>> views = new ArrayDeque<>(List.of(content));
        while (!views.isEmpty()) {
            TerminalView<?> view = views.pop();
            if (view.focused() == focused) {
                return view;
            }
            views.addAll(view.children());
        }
        return null;
    }
}
