/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.gui2.AbstractInteractableComponent;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.Interactable;
import com.googlecode.lanterna.gui2.InteractableRenderer;
import com.googlecode.lanterna.gui2.TextGUIGraphics;
import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.emulib.ui.KeyEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * A screen of a device. While it has the focus, the window gives it the keys first.
 */
abstract class ScreenView<W extends AbstractWidget<?>> extends TerminalView<W> {
    static final String FULL_SCREEN_HINT = "F11: full screen, F12: other windows";
    private static final int MAX_COLORS = 4096;

    private final Map<Integer, TextColor> colors = new HashMap<>();
    private final Screen screen = new Screen();
    private Screen fullScreen; // null if the screen is not over the whole terminal

    ScreenView(W widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
    }

    @Override
    final Component component() {
        return screen;
    }

    @Override
    final Interactable focused() {
        return (fullScreen == null) ? screen : fullScreen;
    }

    @Override
    final String hint() {
        String tooltip = super.hint();
        return tooltip.isEmpty() ? FULL_SCREEN_HINT : FULL_SCREEN_HINT + ", " + tooltip;
    }

    /**
     * Creates another component with the same content, for the whole terminal. It has the focus instead of the first one.
     *
     * @return component
     */
    final Interactable enterFullScreen() {
        fullScreen = new Screen();
        return fullScreen;
    }

    final void leaveFullScreen() {
        fullScreen = null;
    }

    /**
     * Gives a key to the plugin.
     *
     * @param event key
     * @return true if the plugin used the key
     */
    abstract boolean keyChanged(KeyEvent event);

    abstract boolean hasKeyListener();

    /**
     * Tells the plugin that the screen got or lost the focus.
     */
    abstract void focusChanged(boolean focused);

    abstract TerminalSize preferredSize();

    /**
     * @param size size of the component
     * @return position of the cursor; null if it is hidden
     */
    abstract TerminalPosition cursor(TerminalSize size);

    abstract void drawScreen(TextGUIGraphics graphics);

    /**
     * Tells the plugin that the screen got the focus.
     */
    final void focusGained() {
        focusChanged(true);
    }

    /**
     * Tells the plugin that the screen lost the focus.
     */
    final void focusLost() {
        if (!isDisposed()) {
            focusChanged(false);
        }
    }

    @Override
    void dispose() {
        super.dispose();
        focusChanged(false);
    }

    final void redraw() {
        screen.invalidate();
        if (fullScreen != null) {
            fullScreen.invalidate();
        }
    }

    final TextColor color(int rgb) {
        if (colors.size() > MAX_COLORS) {
            colors.clear();
        }
        return colors.computeIfAbsent(rgb & 0xFFFFFF, TerminalStyles::color);
    }

    private final class Screen extends AbstractInteractableComponent<Screen> {

        @Override
        protected void afterEnterFocus(FocusChangeDirection direction, Interactable previouslyInFocus) {
            focusGained();
        }

        @Override
        protected void afterLeaveFocus(FocusChangeDirection direction, Interactable nextInFocus) {
            focusLost();
        }

        @Override
        protected InteractableRenderer<Screen> createDefaultRenderer() {
            return new InteractableRenderer<>() {
                @Override
                public TerminalPosition getCursorLocation(Screen component) {
                    return cursor(component.getSize());
                }

                @Override
                public TerminalSize getPreferredSize(Screen component) {
                    return preferredSize();
                }

                @Override
                public void drawComponent(TextGUIGraphics graphics, Screen component) {
                    graphics.applyThemeStyle(component.getThemeDefinition().getNormal());
                    drawScreen(graphics);
                }
            };
        }
    }
}
