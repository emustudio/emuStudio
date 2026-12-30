/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
import net.emustudio.application.ui.ButtonWidget;
import net.emustudio.application.ui.WindowWidget;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.Style;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * A window of the terminal. Its views are created when it opens and disposed when it closes.
 * <p>
 * Keys go first to a focused screen with a key listener, then to the focused widget if it uses the key, then to the
 * listener of the window, then to shortcuts of buttons, and at last they move the focus or close the window by Escape.
 * F12 is reserved for switching windows and F11 for showing only the focused screen. Shift+Tab leaves a screen for other
 * widgets of its window; on them, keys which move the focus and Escape are not given to the listener of the window. A
 * terminal does not tell when a key is released, so the release is generated shortly after the last press. Presses and
 * releases of Shift, Ctrl and Alt are generated for a screen, too.
 */
final class TerminalWindow extends BasicWindow {
    static final long RELEASE_MILLIS = 100;
    private static final String LEAVE_SCREEN_HINT = "Shift+Tab: buttons, ";
    private static final Set<KeyType> FOCUS_KEYS = EnumSet.of(
            KeyType.Tab, KeyType.ReverseTab, KeyType.ArrowLeft, KeyType.ArrowRight, KeyType.ArrowUp, KeyType.ArrowDown,
            KeyType.Escape
    );

    private final WindowWidget widget;
    private final TerminalScheduler scheduler;
    private final boolean main;
    private final Runnable switchWindow;
    private final ContainerView content;
    private final Label hint = new Label("");
    private final Panel root = new Panel(new LinearLayout(Direction.VERTICAL).setSpacing(0));
    private final Set<Window.Hint> usualHints;
    private ScreenView<?> fullScreen; // null if all widgets are shown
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
        this.usualHints = main
                ? Set.of(Window.Hint.FULL_SCREEN)
                : widget.isModal()
                ? Set.of(Window.Hint.CENTERED, Window.Hint.FIT_TERMINAL_WINDOW, Window.Hint.MODAL)
                : Set.of(Window.Hint.CENTERED, Window.Hint.FIT_TERMINAL_WINDOW);
        setHints(usualHints);

        root.addComponent(content.component(), LinearLayout.createLayoutData(
                LinearLayout.Alignment.Fill, LinearLayout.GrowPolicy.CanGrow
        ));
        LabelView.apply(hint, Set.of(Style.MUTED));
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
        boolean fullScreenHidden = false;
        if (fullScreen != null) {
            if (!fullScreen.isDisposed() && fullScreen.isShownVisible()) {
                return;
            }
            leaveFullScreen();
            fullScreenHidden = true;
        }
        Interactable focusedNow = getFocusedInteractable();
        if (focusedNow == null || focusedNow.getBasePane() != this) {
            Interactable first = ((Container) getComponent()).nextFocus(null);
            if (first != null) {
                setFocusedInteractable(first);
            }
        }
        if (fullScreenHidden && focusedView() instanceof ScreenView) {
            // The device replaced one screen by another
            enterFullScreen((ScreenView<?>) focusedView());
            return;
        }
        String title = widget.getTitle();
        if (!title.equals(getTitle())) {
            setTitle(title);
        }
        TerminalView<?> focused = focusedView();
        String text = (focused == null) ? "" : focused.hint();
        if (takesKeys(focused) && hasMoreWidgets()) {
            text = LEAVE_SCREEN_HINT + text;
        }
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
     * Called when the window became active.
     */
    void activated() {
        widget.userFocusGained();
        TerminalView<?> focused = focusedView();
        if (focused instanceof ScreenView) {
            ((ScreenView<?>) focused).focusGained();
        }
    }

    /**
     * Called when another window or dialog became active.
     */
    void deactivated() {
        releaseNow();
        TerminalView<?> focused = focusedView();
        if (focused instanceof ScreenView) {
            ((ScreenView<?>) focused).focusLost();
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
        boolean plain = !key.isCtrlDown() && !key.isAltDown() && !key.isShiftDown();
        if (plain && key.getKeyType() == KeyType.F12) {
            switchWindow.run();
            return true;
        }
        TerminalView<?> focused = focusedView();
        if (plain && key.getKeyType() == KeyType.F11 && focused instanceof ScreenView) {
            if (fullScreen == null) {
                enterFullScreen((ScreenView<?>) focused);
            } else {
                leaveFullScreen();
            }
            return true;
        }
        Optional<KeyEvent> event = TerminalKeys.toEvent(key, true);
        if (takesKeys(focused)) {
            if (key.getKeyType() == KeyType.ReverseTab && hasMoreWidgets()) {
                return super.handleInput(key);
            }
            if (event.isPresent() && press(focused, event.get())) {
                return true;
            }
        } else if (focused != null && focused.usesKey(key)) {
            return super.handleInput(key);
        }
        boolean movesFocus = FOCUS_KEYS.contains(key.getKeyType())
                && !takesKeys(focused)
                && usableViews(ScreenView.class).anyMatch(TerminalWindow::takesKeys);
        if (!movesFocus && event.isPresent() && widget.hasKeyListener() && press(widget, event.get())) {
            return true;
        }
        if (event.isPresent() && shortcut(event.get().getKey())) {
            return true;
        }
        if (super.handleInput(key)) {
            return true;
        }
        if (key.getKeyType() == KeyType.Enter && pressButton(ButtonWidget::isPrimary)) {
            return true;
        }
        if (key.getKeyType() == KeyType.Escape && !main) {
            widget.userClose();
            return true;
        }
        return false;
    }

    private void enterFullScreen(ScreenView<?> screen) {
        fullScreen = screen;
        Interactable component = screen.enterFullScreen();
        setHints(Set.of(Window.Hint.FULL_SCREEN, Window.Hint.NO_DECORATIONS));
        setComponent(component);
        setFocusedInteractable(component);
    }

    private void leaveFullScreen() {
        ScreenView<?> screen = fullScreen;
        fullScreen = null;
        screen.leaveFullScreen();
        setHints(usualHints);
        setComponent(root);
        if (!screen.isDisposed() && screen.isShownVisible()) {
            setFocusedInteractable(screen.focused());
        }
    }

    private static boolean takesKeys(TerminalView<?> view) {
        return view instanceof ScreenView && ((ScreenView<?>) view).hasKeyListener();
    }

    private boolean hasMoreWidgets() {
        return fullScreen == null && root.nextFocus(null) != root.previousFocus(null);
    }

    /**
     * Gives a pressed key to a target, and releases it later.
     */
    private boolean press(Object target, KeyEvent event) {
        if (pressed != null && (target != pressedTarget || !pressed.getKey().equals(event.getKey()))) {
            releaseNow();
        }
        List<KeyEvent> newModifiers = (pressed == null && target instanceof ScreenView)
                ? modifiers(event.getKey(), true)
                : List.of();
        newModifiers.forEach(modifier -> send(target, modifier));
        if (!send(target, event)) {
            if (!newModifiers.isEmpty()) {
                modifiers(event.getKey(), false).forEach(modifier -> send(target, modifier));
            }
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
            if (target instanceof ScreenView) {
                modifiers(released.getKey(), false).forEach(modifier -> send(target, modifier));
            }
        }
    }

    /**
     * Returns events of the keys which are held together with another key. A terminal does not report them, but devices
     * with a keyboard matrix need them.
     */
    private static List<KeyEvent> modifiers(Key key, boolean pressed) {
        List<KeyEvent> events = new ArrayList<>();
        if (key.isShift()) {
            events.add(new KeyEvent(Key.of(Key.Code.SHIFT), KeyEvent.NO_CHARACTER, pressed));
        }
        if (key.isCtrl()) {
            events.add(new KeyEvent(Key.of(Key.Code.CTRL), KeyEvent.NO_CHARACTER, pressed));
        }
        if (key.isAlt()) {
            events.add(new KeyEvent(Key.of(Key.Code.ALT), KeyEvent.NO_CHARACTER, pressed));
        }
        return events;
    }

    private static boolean send(Object target, KeyEvent event) {
        if (target instanceof ScreenView) {
            ScreenView<?> screen = (ScreenView<?>) target;
            return !screen.isDisposed() && screen.keyChanged(event);
        }
        return ((WindowWidget) target).userKey(event);
    }

    /**
     * Presses a button, or switches a toggle, which has the key as its shortcut.
     */
    private boolean shortcut(Key key) {
        return pressButton(button -> key.equals(button.getShortcut())) || switchToggle(key);
    }

    private boolean pressButton(Predicate<ButtonWidget> condition) {
        Optional<ButtonView> button = usableViews(ButtonView.class)
                .filter(view -> condition.test(view.widget))
                .findFirst();
        button.ifPresent(view -> view.widget.userClicked());
        return button.isPresent();
    }

    private boolean switchToggle(Key key) {
        Optional<ToggleView> toggle = usableViews(ToggleView.class)
                .filter(view -> key.equals(view.widget.getShortcut()))
                .findFirst();
        toggle.ifPresent(view -> {
            view.widget.userChanged(!view.widget.isOn());
            view.refresh();
        });
        return toggle.isPresent();
    }

    /**
     * Finds views of a type which the user can see and use now.
     */
    private <V extends TerminalView<?>> Stream<V> usableViews(Class<V> type) {
        List<V> result = new ArrayList<>();
        Deque<TerminalView<?>> views = new ArrayDeque<>(List.of(content));
        while (!views.isEmpty()) {
            TerminalView<?> view = views.pop();
            if (!view.isShownVisible() || view.component().getBasePane() != this) {
                continue;
            }
            if (type.isInstance(view) && view.isShownEnabled()) {
                result.add(type.cast(view));
            }
            views.addAll(view.children());
        }
        return result.stream();
    }

    /**
     * Returns the view whose component has the focus.
     *
     * @return view; null if nothing has the focus
     */
    TerminalView<?> focusedView() {
        if (fullScreen != null) {
            return fullScreen;
        }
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
