/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;

import java.util.Optional;

/**
 * Translates keys between Lanterna and emuLib.
 * <p>
 * A terminal tells only which character was typed. Characters which need Shift on a US keyboard are given as the key
 * with Shift, e.g. '!' is Shift+1.
 */
final class TerminalKeys {
    private static final String SHIFTED = "~!@#$%^&*()_+{}|:\"<>?";
    private static final String UNSHIFTED = "`1234567890-=[]\\;',./";

    private TerminalKeys() {
    }

    /**
     * Returns the key of a key stroke.
     *
     * @param stroke key stroke
     * @return key; empty if the stroke is not a key (e.g. mouse or end of input)
     */
    static Optional<Key> toKey(KeyStroke stroke) {
        Key key = null;
        KeyType type = stroke.getKeyType();
        switch (type) {
            case Character:
                key = characterKey(stroke.getCharacter());
                break;
            case Escape:
                key = Key.of(Key.Code.ESCAPE);
                break;
            case Backspace:
                key = Key.of(Key.Code.BACKSPACE);
                break;
            case ArrowLeft:
                key = Key.of(Key.Code.LEFT);
                break;
            case ArrowRight:
                key = Key.of(Key.Code.RIGHT);
                break;
            case ArrowUp:
                key = Key.of(Key.Code.UP);
                break;
            case ArrowDown:
                key = Key.of(Key.Code.DOWN);
                break;
            case Insert:
                key = Key.of(Key.Code.INSERT);
                break;
            case Delete:
                key = Key.of(Key.Code.DELETE);
                break;
            case Home:
                key = Key.of(Key.Code.HOME);
                break;
            case End:
                key = Key.of(Key.Code.END);
                break;
            case PageUp:
                key = Key.of(Key.Code.PAGE_UP);
                break;
            case PageDown:
                key = Key.of(Key.Code.PAGE_DOWN);
                break;
            case Tab:
                key = Key.of(Key.Code.TAB);
                break;
            case ReverseTab:
                key = Key.of(Key.Code.TAB).withShift();
                break;
            case Enter:
                key = Key.of(Key.Code.ENTER);
                break;
            case F1:
            case F2:
            case F3:
            case F4:
            case F5:
            case F6:
            case F7:
            case F8:
            case F9:
            case F10:
            case F11:
            case F12:
                key = Key.of(Key.Code.valueOf(type.name()));
                break;
            default:
                return Optional.empty();
        }
        if (stroke.isCtrlDown()) {
            key = key.withCtrl();
        }
        if (stroke.isAltDown()) {
            key = key.withAlt();
        }
        if (stroke.isShiftDown() && !key.isShift()) {
            key = key.withShift();
        }
        return Optional.of(key);
    }

    /**
     * Returns the event of a pressed or released key.
     *
     * @param stroke  key stroke
     * @param pressed true if the key was pressed
     * @return event; empty if the stroke is not a key
     */
    static Optional<KeyEvent> toEvent(KeyStroke stroke, boolean pressed) {
        return toKey(stroke).map(key -> new KeyEvent(key, character(stroke), pressed));
    }

    /**
     * Returns the character which the key writes, without the effect of Ctrl.
     *
     * @param stroke key stroke
     * @return character, or {@link KeyEvent#NO_CHARACTER}
     */
    static char character(KeyStroke stroke) {
        if (stroke.getKeyType() != KeyType.Character) {
            return KeyEvent.NO_CHARACTER;
        }
        char c = stroke.getCharacter();
        return (c < 0x20 || c == 0x7F) ? KeyEvent.NO_CHARACTER : c;
    }

    private static Key characterKey(char c) {
        if (c == ' ') {
            return Key.of(Key.Code.SPACE);
        }
        if (c >= 'a' && c <= 'z') {
            return Key.of(c);
        }
        if (c >= 'A' && c <= 'Z') {
            return Key.of(c).withShift();
        }
        int shifted = SHIFTED.indexOf(c);
        if (shifted >= 0) {
            return Key.of(UNSHIFTED.charAt(shifted)).withShift();
        }
        if (UNSHIFTED.indexOf(c) >= 0) {
            return Key.of(c);
        }
        return Key.of(Key.Code.OTHER);
    }
}
