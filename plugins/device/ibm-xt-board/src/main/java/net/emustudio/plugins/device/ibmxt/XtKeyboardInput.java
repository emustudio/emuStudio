/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.HashSet;
import java.util.Set;

/** Translates host keyboard events to XT make and break scan codes. */
final class XtKeyboardInput extends KeyAdapter implements FocusListener {
    private final XtKeyboard keyboard;
    private final Set<Integer> pressed = new HashSet<>();

    XtKeyboardInput(XtKeyboard keyboard) { this.keyboard = keyboard; }

    @Override public void keyPressed(KeyEvent event) {
        int scan = XtKeyboard.scanCode(event);
        if (scan != 0) {
            pressed.add(scan);
            keyboard.enqueue(scan);
            event.consume();
        }
    }

    @Override public void keyReleased(KeyEvent event) {
        int scan = XtKeyboard.scanCode(event);
        if (pressed.remove(scan)) {
            keyboard.enqueue(scan | 0x80);
            event.consume();
        }
    }

    @Override public void focusGained(FocusEvent event) { }

    @Override public void focusLost(FocusEvent event) {
        pressed.forEach(scan -> keyboard.enqueue(scan | 0x80));
        pressed.clear();
    }
}
