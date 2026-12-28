/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

import java.util.ArrayList;
import java.util.List;

/**
 * On-screen keyboard of the IBM PC/XT. A click types a key; Ctrl, Shift and Alt stay pressed until the next click.
 */
final class KeyboardPanel {
    // Rows of keys: XT make code and label
    private static final Object[][] FUNCTION_KEYS = {
            {59, "F1", 60, "F2"}, {61, "F3", 62, "F4"}, {63, "F5", 64, "F6"}, {65, "F7", 66, "F8"}, {67, "F9", 68, "F10"}
    };
    private static final Object[][] MAIN_KEYS = {
            {1, "Esc", 2, "1 !", 3, "2 @", 4, "3 #", 5, "4 $", 6, "5 %", 7, "6 ^", 8, "7 &", 9, "8 *", 10, "9 (", 11, "0 )",
                    12, "- _", 13, "= +", 14, "Backspace"},
            {15, "Tab", 16, "Q", 17, "W", 18, "E", 19, "R", 20, "T", 21, "Y", 22, "U", 23, "I", 24, "O", 25, "P",
                    26, "[ {", 27, "] }", 28, "Enter"},
            {29, "Ctrl", 30, "A", 31, "S", 32, "D", 33, "F", 34, "G", 35, "H", 36, "J", 37, "K", 38, "L",
                    39, "; :", 40, "' \"", 41, "` ~"},
            {42, "Shift", 43, "\\ |", 44, "Z", 45, "X", 46, "C", 47, "V", 48, "B", 49, "N", 50, "M", 51, ", <", 52, ". >",
                    53, "/ ?", 54, "Shift", 55, "* PrtSc"},
            {56, "Alt", 57, "Space", 58, "Caps Lock"}
    };
    private static final Object[][] KEYPAD = {
            {69, "Num Lock", 70, "Scroll Lock"},
            {71, "7 Home", 72, "8 \u2191", 73, "9 PgUp", 74, "-"},
            {75, "4 \u2190", 76, "5", 77, "6 \u2192", 78, "+"},
            {79, "1 End", 80, "2 \u2193", 81, "3 PgDn"},
            {82, "0 Ins", 83, ". Del"}
    };
    private static final List<Integer> MODIFIERS = List.of(29, 42, 54, 56);
    private static final int SPACE = 57;

    private final Panel panel;
    private final XtKeyboardContext keyboard;
    private final Runnable afterClick;
    private final List<Toggle> modifiers = new ArrayList<>();

    KeyboardPanel(Panel panel, XtKeyboardContext keyboard, Runnable afterClick) {
        this.panel = panel;
        this.keyboard = keyboard;
        this.afterClick = afterClick;
        addKeys(panel.column(), FUNCTION_KEYS);
        addKeys(panel.column().grow(), MAIN_KEYS);
        addKeys(panel.column(), KEYPAD);
        panel.visible(false);
    }

    void visible(boolean visible) {
        panel.visible(visible);
    }

    void clearModifiers() {
        modifiers.forEach(modifier -> modifier.on(false));
    }

    private void addKeys(Panel column, Object[][] rows) {
        column.gap(2);
        for (Object[] keys : rows) {
            Panel row = column.row().gap(2);
            for (int i = 0; i < keys.length; i += 2) {
                addKey(row, (int) keys[i], (String) keys[i + 1]);
            }
        }
    }

    private void addKey(Panel row, int scanCode, String label) {
        if (MODIFIERS.contains(scanCode)) {
            modifiers.add(row.toggleButton(label).onChange(down -> {
                keyboard.setOverlayKey(scanCode, down);
                afterClick.run();
            }));
            return;
        }
        var key = row.button(label, () -> {
            keyboard.setOverlayKey(scanCode, true);
            keyboard.setOverlayKey(scanCode, false);
            afterClick.run();
        });
        if (scanCode == SPACE) {
            key.grow();
        }
    }
}
