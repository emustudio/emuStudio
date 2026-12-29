/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Keyboard of the IBM PC/XT made of buttons. A key is down while its button is held; Ctrl, Shift and Alt stay pressed
 * until the next click.
 */
final class KeyboardButtons implements KeyboardView {
    // Rows of keys: XT make code and label. Rows of a block have the same number of places; WIDE_KEYS take two
    private static final Object[][] FUNCTION_KEYS = {
            {59, "F1", 60, "F2"}, {61, "F3", 62, "F4"}, {63, "F5", 64, "F6"}, {65, "F7", 66, "F8"}, {67, "F9", 68, "F10"}
    };
    private static final Object[][] MAIN_KEYS = {
            {1, "Esc", 2, "1 !", 3, "2 @", 4, "3 #", 5, "4 $", 6, "5 %", 7, "6 ^", 8, "7 &", 9, "8 *", 10, "9 (", 11, "0 )",
                    12, "- _", 13, "= +", 14, "Bksp"},
            {15, "Tab", 16, "Q", 17, "W", 18, "E", 19, "R", 20, "T", 21, "Y", 22, "U", 23, "I", 24, "O", 25, "P",
                    26, "[ {", 27, "] }", 28, "Enter"},
            {29, "Ctrl", 30, "A", 31, "S", 32, "D", 33, "F", 34, "G", 35, "H", 36, "J", 37, "K", 38, "L",
                    39, "; :", 40, "' \"", 41, "` ~"},
            {42, "Shift", 43, "\\ |", 44, "Z", 45, "X", 46, "C", 47, "V", 48, "B", 49, "N", 50, "M", 51, ", <", 52, ". >",
                    53, "/ ?", 54, "Shift"}
    };
    private static final Object[][] KEYPAD = {
            {69, "Num Lock", 70, "Scroll Lock"},
            {71, "7 Home", 72, "8 \u2191", 73, "9 PgUp", 74, "-"},
            {75, "4 \u2190", 76, "5", 77, "6 \u2192", 78, "+"},
            {79, "1 End", 80, "2 \u2193", 81, "3 PgDn", 55, "PrtSc"},
            {82, "0 Ins", 83, ". Del"}
    };
    // The spaces make Alt as wide as other keys
    private static final Object[] BOTTOM_KEYS = {56, "   Alt   ", 57, "Space", 58, "Caps Lock"};
    private static final int SPACE = 57;
    private static final List<Integer> WIDE_KEYS = List.of(29, 42, 69, 70, 82, 83);
    private static final List<Integer> MODIFIERS = List.of(29, 42, 54, 56);
    private static final int GAP = 3;
    private static final int BLOCK_GAP = 12;

    private final Panel panel;
    private final XtKeyboardContext keyboard;
    private final Runnable afterClick;
    private final List<Toggle> modifiers = new ArrayList<>();
    private final Map<Integer, Consumer<Boolean>> pressedLooks = new HashMap<>(); // of keys by their make codes

    KeyboardButtons(Panel panel, XtKeyboardContext keyboard, Runnable afterClick) {
        this.panel = panel;
        this.keyboard = keyboard;
        this.afterClick = afterClick;
        panel.gap(BLOCK_GAP);
        addKeys(panel.column(), FUNCTION_KEYS);
        Panel main = panel.column().grow();
        addKeys(main, MAIN_KEYS);
        Panel bottom = main.row().gap(GAP);
        for (int i = 0; i < BOTTOM_KEYS.length; i += 2) {
            Panel tile = bottom.tiles(1); // as high as keys in the other rows
            if ((int) BOTTOM_KEYS[i] == SPACE) {
                tile.grow();
            }
            addKey(tile, (int) BOTTOM_KEYS[i], (String) BOTTOM_KEYS[i + 1]);
        }
        addKeys(panel.column(), KEYPAD);
        panel.visible(false);
    }

    @Override
    public void visible(boolean visible) {
        panel.visible(visible);
    }

    @Override
    public void clearModifiers() {
        modifiers.forEach(modifier -> modifier.on(false));
    }

    @Override
    public void showHostKeys(Set<Integer> scanCodes) {
        pressedLooks.forEach((scanCode, look) -> look.accept(scanCodes.contains(scanCode)));
    }

    private void addKeys(Panel column, Object[][] rows) {
        column.gap(GAP);
        for (Object[] keys : rows) {
            // Tiles are equally large, so a tile with one wide key or with two keys keeps the columns aligned
            Panel row = column.tiles(places(keys) / 2).gap(GAP);
            int i = 0;
            while (i < keys.length) {
                boolean wide = WIDE_KEYS.contains((int) keys[i]);
                Panel tile = row.tiles(wide ? 1 : 2).gap(GAP);
                for (int end = i + (wide ? 2 : 4); i < end; i += 2) {
                    addKey(tile, (int) keys[i], (String) keys[i + 1]);
                }
            }
        }
    }

    private static int places(Object[] keys) {
        int places = 0;
        for (int i = 0; i < keys.length; i += 2) {
            places += WIDE_KEYS.contains((int) keys[i]) ? 2 : 1;
        }
        return places;
    }

    private void addKey(Panel row, int scanCode, String label) {
        if (MODIFIERS.contains(scanCode)) {
            Toggle modifier = row.toggleButton(label).onChange(down -> {
                keyboard.setOverlayKey(scanCode, down);
                afterClick.run();
            });
            modifiers.add(modifier);
            pressedLooks.put(scanCode, modifier::pressed);
            return;
        }
        Button key = row.button(label, afterClick).onPress(down -> keyboard.setOverlayKey(scanCode, down));
        pressedLooks.put(scanCode, key::pressed);
    }
}
