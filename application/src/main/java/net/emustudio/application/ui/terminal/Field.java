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

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.gui2.Interactable;
import com.googlecode.lanterna.gui2.TextBox;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;

import java.util.function.IntConsumer;

/**
 * One-line text box which tells when the user confirms the text, steps it by arrows or leaves it.
 */
final class Field extends TextBox {
    private Runnable onEnter;
    private IntConsumer onStep;
    private Runnable onLeave;

    Field(int columns) {
        super(new TerminalSize(columns, 1), "", Style.SINGLE_LINE);
    }

    void onEnter(Runnable action) {
        this.onEnter = action;
    }

    void onStep(IntConsumer action) {
        this.onStep = action;
    }

    void onLeave(Runnable action) {
        this.onLeave = action;
    }

    void setColumns(int columns) {
        if (getPreferredSize().getColumns() != columns) {
            setPreferredSize(new TerminalSize(columns, 1));
        }
    }

    /**
     * Tells whether the field does something with the key.
     *
     * @param key key
     * @return true if the key edits the text or moves the caret
     */
    boolean usesKey(KeyStroke key) {
        if (key.isCtrlDown() || key.isAltDown()) {
            return false;
        }
        switch (key.getKeyType()) {
            case Enter:
                return onEnter != null;
            case ArrowUp:
            case ArrowDown:
                return onStep != null && !isReadOnly();
            case Character:
            case Backspace:
            case Delete:
                return !isReadOnly();
            case ArrowLeft:
            case ArrowRight:
            case Home:
            case End:
                return true;
            default:
                return false;
        }
    }

    @Override
    public synchronized Result handleKeyStroke(KeyStroke keyStroke) {
        boolean plain = !keyStroke.isCtrlDown() && !keyStroke.isAltDown();
        if (plain && keyStroke.getKeyType() == KeyType.Enter && onEnter != null) {
            onEnter.run();
            return Result.HANDLED;
        }
        if (plain && onStep != null && !isReadOnly()) {
            if (keyStroke.getKeyType() == KeyType.ArrowUp) {
                onStep.accept(1);
                return Result.HANDLED;
            } else if (keyStroke.getKeyType() == KeyType.ArrowDown) {
                onStep.accept(-1);
                return Result.HANDLED;
            }
        }
        return super.handleKeyStroke(keyStroke);
    }

    @Override
    protected void afterLeaveFocus(FocusChangeDirection direction, Interactable nextInFocus) {
        super.afterLeaveFocus(direction, nextInFocus);
        if (onLeave != null) {
            onLeave.run();
        }
    }
}
