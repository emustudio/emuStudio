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
package net.emustudio.plugins.device.zxspectrum.display;

import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.jcip.annotations.ThreadSafe;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Keyboard matrix of the ZX Spectrum: 8 half-rows of 5 keys.
 * <p>
 * Host keys are pressed and released by {@link KeyEvent}s, so several keys can be held at once. The CPU reads the
 * matrix on another thread.
 */
@ThreadSafe
public class Keyboard implements KeyListener {
    public static final int HALF_ROWS = 8;
    public static final int KEYS_IN_HALF_ROW = 5;

    // Keys are numbered half-row * 5 + bit. Half-row n is selected by address line A(8+n).
    public static final int CAPS_SHIFT = 0;
    public static final int SYMBOL_SHIFT = 7 * KEYS_IN_HALF_ROW + 1;
    public static final int ENTER = 6 * KEYS_IN_HALF_ROW;
    public static final int SPACE = 7 * KEYS_IN_HALF_ROW;

    private static final String[] HALF_ROW_KEYS = {
            "\0ZXCV", "ASDFG", "QWERT", "12345", "09876", "POIUY", "\nLKJH", " \0MNB"
    };
    private static final Map<Character, Integer> KEY_OF_CHARACTER = new HashMap<>();
    private static final Map<Character, Integer> SYMBOLS = new HashMap<>();
    private static final Map<Key.Code, Long> KEYS_OF_CODE = new EnumMap<>(Key.Code.class);

    static {
        for (int halfRow = 0; halfRow < HALF_ROWS; halfRow++) {
            for (int bit = 0; bit < KEYS_IN_HALF_ROW; bit++) {
                char c = HALF_ROW_KEYS[halfRow].charAt(bit);
                if (c != '\0') {
                    KEY_OF_CHARACTER.put(c, halfRow * KEYS_IN_HALF_ROW + bit);
                }
            }
        }
        for (Key.Code code : Key.Code.values()) {
            String text = code.toString();
            if (text.length() == 1 && Character.isLetterOrDigit(text.charAt(0))) {
                KEYS_OF_CODE.put(code, mask(KEY_OF_CHARACTER.get(text.charAt(0))));
            }
        }
        KEYS_OF_CODE.put(Key.Code.ENTER, mask(ENTER));
        KEYS_OF_CODE.put(Key.Code.NUMPAD_ENTER, mask(ENTER));
        KEYS_OF_CODE.put(Key.Code.SPACE, mask(SPACE));
        KEYS_OF_CODE.put(Key.Code.SHIFT, mask(CAPS_SHIFT));
        KEYS_OF_CODE.put(Key.Code.CTRL, mask(SYMBOL_SHIFT));
        KEYS_OF_CODE.put(Key.Code.ALT, mask(SYMBOL_SHIFT));
        KEYS_OF_CODE.put(Key.Code.BACKSPACE, mask(CAPS_SHIFT) | mask(key('0')));
        KEYS_OF_CODE.put(Key.Code.DELETE, mask(CAPS_SHIFT) | mask(key('0')));
        KEYS_OF_CODE.put(Key.Code.LEFT, mask(CAPS_SHIFT) | mask(key('5')));
        KEYS_OF_CODE.put(Key.Code.DOWN, mask(CAPS_SHIFT) | mask(key('6')));
        KEYS_OF_CODE.put(Key.Code.UP, mask(CAPS_SHIFT) | mask(key('7')));
        KEYS_OF_CODE.put(Key.Code.RIGHT, mask(CAPS_SHIFT) | mask(key('8')));

        // Symbols written with SYMBOL SHIFT, as printed on the keys
        String symbols = "!1@2#3$4%5&6'7(8)9_0<R>T;O\"P^H-J+K=L:Z?C/V*B,N.M";
        for (int i = 0; i < symbols.length(); i += 2) {
            SYMBOLS.put(symbols.charAt(i), key(symbols.charAt(i + 1)));
        }
    }

    private final Map<Key.Code, Long> held = new EnumMap<>(Key.Code.class); // guarded by this
    private final Set<Key.Code> heldSymbols = EnumSet.noneOf(Key.Code.class); // guarded by this
    private volatile long matrix;

    /**
     * Returns the number of a key of the Spectrum.
     *
     * @param label letter, digit, {@code '\n'} for ENTER or {@code ' '} for SPACE
     * @return number of the key; it is half-row * 5 + bit
     */
    public static int key(char label) {
        Integer key = KEY_OF_CHARACTER.get(label);
        if (key == null) {
            throw new IllegalArgumentException("There is no key " + label);
        }
        return key;
    }

    private static long mask(int key) {
        return 1L << key;
    }

    /**
     * Presses or releases a host key.
     *
     * @param event key event
     * @return true if the key is used by the Spectrum
     */
    @Override
    public boolean keyChanged(KeyEvent event) {
        Key.Code code = event.getKey().getCode();
        synchronized (this) {
            if (!event.isPressed()) {
                heldSymbols.remove(code);
                boolean used = held.remove(code) != null;
                update();
                return used;
            }
            Long keys = KEYS_OF_CODE.get(code);
            boolean symbol = false;
            if (keys == null) {
                char character = event.getCharacter();
                Integer symbolKey = SYMBOLS.get(character);
                Integer key = KEY_OF_CHARACTER.get(Character.toUpperCase(character));
                if (symbolKey != null) {
                    keys = mask(SYMBOL_SHIFT) | mask(symbolKey);
                    symbol = true;
                } else if (key != null && Character.isLetterOrDigit(character)) {
                    keys = mask(key);
                } else {
                    return false;
                }
            }
            held.put(code, keys);
            if (symbol) {
                heldSymbols.add(code);
            } else {
                heldSymbols.remove(code);
            }
            update();
            return true;
        }
    }

    /**
     * Releases all keys, e.g. when the window cannot get the releases any more.
     */
    public void focusLost() {
        synchronized (this) {
            held.clear();
            heldSymbols.clear();
            matrix = 0;
        }
    }

    /**
     * Tells whether a key of the Spectrum is pressed.
     *
     * @param key number of the key, see {@link #key(char)}
     * @return true if it is pressed
     */
    public boolean isPressed(int key) {
        return (matrix & mask(key)) != 0;
    }

    /**
     * Reads the half-rows selected by zero bits of the high byte of the port address.
     *
     * @param highByte high byte of the address, A8 - A15
     * @return bits 0-4: keys of all selected half-rows, 0 = pressed; bits 5-7 are 1
     */
    public int read(int highByte) {
        long pressed = matrix;
        int result = 0x1F;
        for (int halfRow = 0; halfRow < HALF_ROWS; halfRow++) {
            if ((highByte & (1 << halfRow)) == 0) {
                result &= ~(int) (pressed >>> (halfRow * KEYS_IN_HALF_ROW)) & 0x1F;
            }
        }
        return result | 0xE0;
    }

    private void update() {
        long keys = 0;
        boolean symbolHeld = !heldSymbols.isEmpty();
        for (Map.Entry<Key.Code, Long> entry : held.entrySet()) {
            // The host Shift writes the symbol already; CAPS SHIFT with SYMBOL SHIFT would mean the extended mode
            if (!symbolHeld || entry.getKey() != Key.Code.SHIFT) {
                keys |= entry.getValue();
            }
        }
        matrix = keys;
    }
}
