/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import org.junit.Test;

import javax.swing.*;
import java.awt.event.InputEvent;

import static java.awt.event.KeyEvent.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SwingKeysTest {
    private final JPanel source = new JPanel();

    @Test
    public void testCtrlLetterKeepsTheLetter() {
        KeyEvent event = translate(KEY_PRESSED, InputEvent.CTRL_DOWN_MASK, VK_A, (char) 1, KEY_LOCATION_STANDARD);

        assertEquals(Key.of(Key.Code.A).withCtrl(), event.getKey());
        assertEquals('a', event.getCharacter());
        assertTrue(event.isPressed());
        assertEquals('C', translate(KEY_PRESSED, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK, VK_C,
                (char) 3, KEY_LOCATION_STANDARD).getCharacter());
    }

    @Test
    public void testCtrlEnterWritesNothing() {
        KeyEvent event = translate(KEY_PRESSED, InputEvent.CTRL_DOWN_MASK, VK_ENTER, '\n', KEY_LOCATION_STANDARD);

        assertEquals(Key.of(Key.Code.ENTER).withCtrl(), event.getKey());
        assertEquals(KeyEvent.NO_CHARACTER, event.getCharacter());
    }

    @Test
    public void testNumpadEnterIsItsOwnKey() {
        KeyEvent event = translate(KEY_RELEASED, 0, VK_ENTER, '\n', KEY_LOCATION_NUMPAD);

        assertEquals(Key.of(Key.Code.NUMPAD_ENTER), event.getKey());
        assertFalse(event.isPressed());
    }

    @Test
    public void testRightShiftIsDistinguished() {
        assertTrue(translate(KEY_PRESSED, InputEvent.SHIFT_DOWN_MASK, VK_SHIFT, CHAR_UNDEFINED, KEY_LOCATION_RIGHT).isRight());
        assertFalse(translate(KEY_PRESSED, InputEvent.SHIFT_DOWN_MASK, VK_SHIFT, CHAR_UNDEFINED, KEY_LOCATION_LEFT).isRight());
    }

    @Test
    public void testTypedKeysAreNotReported() {
        java.awt.event.KeyEvent typed = new java.awt.event.KeyEvent(
                source, KEY_TYPED, 0, 0, VK_UNDEFINED, 'a', KEY_LOCATION_UNKNOWN
        );

        assertTrue(SwingKeys.toEvent(typed).isEmpty());
    }

    @Test
    public void testShortcutBecomesKeyStroke() {
        assertEquals(
                KeyStroke.getKeyStroke(VK_D, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
                SwingKeys.toKeyStroke(Key.of(Key.Code.D).withCtrl().withShift()).orElseThrow()
        );
        assertTrue(SwingKeys.toKeyStroke(Key.of(Key.Code.OTHER)).isEmpty());
    }

    private KeyEvent translate(int id, int modifiers, int keyCode, char keyChar, int location) {
        return SwingKeys.toEvent(new java.awt.event.KeyEvent(
                source, id, 0, modifiers, keyCode, keyChar, location
        )).orElseThrow();
    }
}
