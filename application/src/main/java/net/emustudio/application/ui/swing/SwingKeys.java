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
package net.emustudio.application.ui.swing;

import net.emustudio.emulib.ui.Key;

import javax.swing.*;
import java.awt.event.InputEvent;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static java.awt.event.KeyEvent.*;

/**
 * Translates keys between AWT and emuLib.
 */
final class SwingKeys {
    private static final Map<Integer, Key.Code> CODES = new HashMap<>();
    private static final Map<Key.Code, Integer> KEY_CODES = new EnumMap<>(Key.Code.class);

    static {
        for (int i = 0; i < 26; i++) {
            map(VK_A + i, Key.Code.valueOf(String.valueOf((char) ('A' + i))));
        }
        for (int i = 0; i < 10; i++) {
            map(VK_0 + i, Key.Code.valueOf("DIGIT_" + i));
            map(VK_NUMPAD0 + i, Key.Code.valueOf("NUMPAD_" + i));
        }
        for (int i = 0; i < 12; i++) {
            map(VK_F1 + i, Key.Code.valueOf("F" + (i + 1)));
        }
        map(VK_BACK_QUOTE, Key.Code.BACK_QUOTE);
        map(VK_MINUS, Key.Code.MINUS);
        map(VK_EQUALS, Key.Code.EQUALS);
        map(VK_OPEN_BRACKET, Key.Code.OPEN_BRACKET);
        map(VK_CLOSE_BRACKET, Key.Code.CLOSE_BRACKET);
        map(VK_BACK_SLASH, Key.Code.BACK_SLASH);
        map(VK_SEMICOLON, Key.Code.SEMICOLON);
        map(VK_QUOTE, Key.Code.QUOTE);
        map(VK_COMMA, Key.Code.COMMA);
        map(VK_PERIOD, Key.Code.PERIOD);
        map(VK_SLASH, Key.Code.SLASH);
        map(VK_SPACE, Key.Code.SPACE);
        map(VK_ENTER, Key.Code.ENTER);
        map(VK_TAB, Key.Code.TAB);
        map(VK_BACK_SPACE, Key.Code.BACKSPACE);
        map(VK_ESCAPE, Key.Code.ESCAPE);
        map(VK_UP, Key.Code.UP);
        map(VK_DOWN, Key.Code.DOWN);
        map(VK_LEFT, Key.Code.LEFT);
        map(VK_RIGHT, Key.Code.RIGHT);
        CODES.put(VK_KP_UP, Key.Code.UP);
        CODES.put(VK_KP_DOWN, Key.Code.DOWN);
        CODES.put(VK_KP_LEFT, Key.Code.LEFT);
        CODES.put(VK_KP_RIGHT, Key.Code.RIGHT);
        map(VK_INSERT, Key.Code.INSERT);
        map(VK_DELETE, Key.Code.DELETE);
        map(VK_HOME, Key.Code.HOME);
        map(VK_END, Key.Code.END);
        map(VK_PAGE_UP, Key.Code.PAGE_UP);
        map(VK_PAGE_DOWN, Key.Code.PAGE_DOWN);
        map(VK_SHIFT, Key.Code.SHIFT);
        map(VK_CONTROL, Key.Code.CTRL);
        map(VK_ALT, Key.Code.ALT);
        map(VK_ALT_GRAPH, Key.Code.ALT_GRAPH);
        map(VK_META, Key.Code.META);
        map(VK_CAPS_LOCK, Key.Code.CAPS_LOCK);
        map(VK_NUM_LOCK, Key.Code.NUM_LOCK);
        map(VK_SCROLL_LOCK, Key.Code.SCROLL_LOCK);
        map(VK_PRINTSCREEN, Key.Code.PRINT_SCREEN);
        map(VK_PAUSE, Key.Code.PAUSE);
        map(VK_ADD, Key.Code.NUMPAD_ADD);
        map(VK_SUBTRACT, Key.Code.NUMPAD_SUBTRACT);
        map(VK_MULTIPLY, Key.Code.NUMPAD_MULTIPLY);
        map(VK_DIVIDE, Key.Code.NUMPAD_DIVIDE);
        map(VK_DECIMAL, Key.Code.NUMPAD_DECIMAL);
    }

    private SwingKeys() {
    }

    private static void map(int keyCode, Key.Code code) {
        CODES.put(keyCode, code);
        KEY_CODES.putIfAbsent(code, keyCode);
    }

    /**
     * Translates a key event.
     *
     * @param event pressed or released key
     * @return emuLib event; empty for typed keys
     */
    static Optional<net.emustudio.emulib.ui.KeyEvent> toEvent(java.awt.event.KeyEvent event) {
        if (event.getID() != KEY_PRESSED && event.getID() != KEY_RELEASED) {
            return Optional.empty();
        }
        Key.Code code = CODES.getOrDefault(event.getKeyCode(), Key.Code.OTHER);
        if (code == Key.Code.ENTER && event.getKeyLocation() == KEY_LOCATION_NUMPAD) {
            code = Key.Code.NUMPAD_ENTER;
        }
        Key key = Key.of(code);
        if (event.isControlDown()) {
            key = key.withCtrl();
        }
        if (event.isAltDown()) {
            key = key.withAlt();
        }
        if (event.isShiftDown()) {
            key = key.withShift();
        }
        return Optional.of(new net.emustudio.emulib.ui.KeyEvent(
                key, character(event), event.getID() == KEY_PRESSED
        ));
    }

    /**
     * Returns the character which the key writes, without the effect of Ctrl.
     *
     * @param event key event
     * @return character, or {@link net.emustudio.emulib.ui.KeyEvent#NO_CHARACTER}
     */
    static char character(java.awt.event.KeyEvent event) {
        char c = event.getKeyChar();
        if (c == CHAR_UNDEFINED) {
            return net.emustudio.emulib.ui.KeyEvent.NO_CHARACTER;
        }
        int keyCode = event.getKeyCode();
        // Ctrl turns letters into control characters, but Enter, Tab, Backspace and Escape write them on their own
        if (event.isControlDown() && c >= 1 && c <= 26 && keyCode >= VK_A && keyCode <= VK_Z) {
            char letter = (char) ('a' + c - 1);
            return event.isShiftDown() ? Character.toUpperCase(letter) : letter;
        }
        if (event.isControlDown() && c >= 27 && c <= 31 && keyCode != VK_ESCAPE) {
            return "[\\]^_".charAt(c - 27);
        }
        if (c < 0x20 || c == 0x7F) {
            return net.emustudio.emulib.ui.KeyEvent.NO_CHARACTER;
        }
        return c;
    }

    /**
     * Translates a shortcut.
     *
     * @param key key
     * @return key stroke for pressing the key; empty for {@link Key.Code#OTHER}
     */
    static Optional<KeyStroke> toKeyStroke(Key key) {
        Integer keyCode = KEY_CODES.get(key.getCode());
        if (keyCode == null) {
            return Optional.empty();
        }
        int modifiers = (key.isCtrl() ? InputEvent.CTRL_DOWN_MASK : 0)
                | (key.isAlt() ? InputEvent.ALT_DOWN_MASK : 0)
                | (key.isShift() ? InputEvent.SHIFT_DOWN_MASK : 0);
        return Optional.of(KeyStroke.getKeyStroke(keyCode, modifiers));
    }
}
