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

import com.googlecode.lanterna.SGR;
import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.gui2.AbstractInteractableComponent;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.Interactable;
import com.googlecode.lanterna.gui2.InteractableRenderer;
import com.googlecode.lanterna.gui2.TextGUIGraphics;
import net.emustudio.application.ui.TextScreenWidget;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.TextAttributes;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

/**
 * Characters of a text screen, drawn with their colors. While it has the focus, the window gives it the keys first.
 */
class TextScreenView extends TerminalView<TextScreenWidget> {
    private final Screen screen = new Screen();
    private final Map<Integer, TextColor> colors = new HashMap<>();
    private final Map<TextAttributes, EnumSet<SGR>> effects = new HashMap<>();
    private TextScreenWidget.Snapshot snapshot;

    TextScreenView(TextScreenWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
    }

    @Override
    Component component() {
        return screen;
    }

    /**
     * Gives a key to the plugin.
     *
     * @param event key
     * @return true if the plugin used the key
     */
    boolean keyChanged(KeyEvent event) {
        return widget.hasKeyListener() && widget.userKey(event);
    }

    boolean hasKeyListener() {
        return widget.hasKeyListener();
    }

    /**
     * Tells the plugin that the screen lost the focus.
     */
    void focusLost() {
        if (!isDisposed()) {
            widget.userFocusLost();
        }
    }

    @Override
    void dispose() {
        super.dispose();
        widget.userFocusLost();
    }

    @Override
    void update() {
        snapshot = widget.snapshot(snapshot);
        if (effects.size() > 1024) {
            effects.clear();
        }
        screen.invalidate();
    }

    private TextColor color(int rgb) {
        return colors.computeIfAbsent(rgb & 0xFFFFFF, TerminalStyles::color);
    }

    private final class Screen extends AbstractInteractableComponent<Screen> {

        @Override
        protected void afterLeaveFocus(FocusChangeDirection direction, Interactable nextInFocus) {
            focusLost();
        }

        @Override
        protected InteractableRenderer<Screen> createDefaultRenderer() {
            return new InteractableRenderer<>() {
                @Override
                public TerminalPosition getCursorLocation(Screen component) {
                    TextScreenWidget.Snapshot shown = snapshot;
                    if (shown == null || !shown.isCursorVisible()) {
                        return null;
                    }
                    return new TerminalPosition(shown.getCursorColumn(), shown.getCursorRow());
                }

                @Override
                public TerminalSize getPreferredSize(Screen component) {
                    TextScreenWidget.Snapshot shown = snapshot;
                    return (shown == null) ? new TerminalSize(1, 1) : new TerminalSize(shown.getColumns(), shown.getRows());
                }

                @Override
                public void drawComponent(TextGUIGraphics graphics, Screen component) {
                    graphics.applyThemeStyle(component.getThemeDefinition().getNormal());
                    TextScreenWidget.Snapshot shown = snapshot;
                    if (shown == null) {
                        return;
                    }
                    int columns = Math.min(shown.getColumns(), graphics.getSize().getColumns());
                    int rows = Math.min(shown.getRows(), graphics.getSize().getRows());
                    for (int row = 0; row < rows; row++) {
                        for (int column = 0; column < columns; column++) {
                            TextAttributes attributes = shown.getAttributes(column, row);
                            graphics.setForegroundColor(color(attributes.getForeground()));
                            graphics.setBackgroundColor(color(attributes.getBackground()));
                            graphics.setModifiers(effects.computeIfAbsent(attributes, TerminalStyles::effects));
                            char c = shown.getChar(column, row);
                            graphics.setCharacter(column, row, Character.isISOControl(c) ? ' ' : c);
                        }
                    }
                }
            };
        }
    }
}
