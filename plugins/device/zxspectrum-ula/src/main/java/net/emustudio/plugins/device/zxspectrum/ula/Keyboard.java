/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.jcip.annotations.ThreadSafe;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * Keyboard matrix of the ZX Spectrum: 8 half-rows of 5 keys.
 * <p>
 * Host keys are pressed and released by {@link KeyEvent}s, so several keys can be held at once. The user can also click
 * keys in the window. The CPU reads the matrix on another thread.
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

    // The ROM reads the keyboard once in a frame
    static final int CLICK_FRAMES = 4;

    private static final long SHIFTS = mask(CAPS_SHIFT) | mask(SYMBOL_SHIFT);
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
    private long clickedShifts; // guarded by this
    private long clickedKeys; // guarded by this
    private boolean clickHeld; // the mouse button is down; guarded by this
    private int clickFrames; // remaining ones; guarded by this
    private long hostKeys; // guarded by this
    private volatile long matrix;
    private volatile Runnable shiftsReleasedListener = () -> {
    };
    private volatile Consumer<Set<Integer>> hostKeysListener = keys -> {
    };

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
     * @return true if the key is used by the Spectrum. Escape is not, but it must not close the window during a game, so
     * the result is true for it, too.
     */
    @Override
    public boolean keyChanged(KeyEvent event) {
        Key.Code code = event.getKey().getCode();
        if (code == Key.Code.ESCAPE) {
            return true;
        }
        synchronized (this) {
            if (!event.isPressed()) {
                heldSymbols.remove(code);
                Long keys = held.remove(code);
                boolean used = keys != null;
                if (used && (keys & ~SHIFTS) != 0) {
                    releaseClickedShifts();
                }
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
     * Releases all host keys, e.g. when the window cannot get the releases any more.
     */
    @Override
    public synchronized void focusLost() {
        held.clear();
        heldSymbols.clear();
        update();
    }

    /**
     * Presses or releases a key by the mouse. A key stays pressed at least for a few frames of the running computer, so
     * that it notices also a short click. A pressed shift is released together with the next key, too. Both shifts
     * together are a key which switches to the extended mode, so they are released after a few frames.
     *
     * @param key     number of the key, see {@link #key(char)}
     * @param pressed true if the key was pressed, false if released
     */
    public synchronized void click(int key, boolean pressed) {
        long keyMask = mask(key);
        if ((keyMask & SHIFTS) != 0) {
            clickedShifts = pressed ? clickedShifts | keyMask : clickedShifts & ~keyMask;
            if (clickedShifts == SHIFTS) {
                clickFrames = CLICK_FRAMES;
            }
        } else if (pressed) {
            clickedKeys |= keyMask;
            clickHeld = true;
            clickFrames = CLICK_FRAMES;
        } else {
            clickHeld = false;
            if (clickFrames == 0) {
                releaseClicked();
            }
        }
        update();
    }

    /**
     * Releases all keys pressed by the mouse.
     */
    public synchronized void releaseClicked() {
        clickHeld = false;
        clickFrames = 0;
        clickedKeys = 0;
        releaseClickedShifts();
        update();
    }

    private void releaseClickedShifts() {
        if (clickedShifts != 0) {
            clickedShifts = 0;
            shiftsReleasedListener.run();
        }
    }

    /**
     * Tells that the computer finished a frame of the picture.
     */
    synchronized void nextFrame() {
        if (clickFrames > 0 && --clickFrames == 0 && !clickHeld) {
            releaseClicked();
        }
    }

    /**
     * Sets a listener called when shifts pressed by the mouse were released by something else than their click. It can
     * be called by any thread, and it must not wait for another one.
     *
     * @param listener listener
     */
    public void setShiftsReleasedListener(Runnable listener) {
        shiftsReleasedListener = Objects.requireNonNull(listener);
    }

    /**
     * Sets a listener called when the user pressed or released keys of the Spectrum by the host keyboard. It gets numbers
     * of all keys which are held this way. It must not wait for another thread.
     *
     * @param listener listener
     */
    public void setHostKeysListener(Consumer<Set<Integer>> listener) {
        hostKeysListener = Objects.requireNonNull(listener);
    }

    /**
     * Tells whether a key of the Spectrum is pressed.
     *
     * @param key number of the key, see {@link #key(char)}
     * @return true if it is pressed
     */
    boolean isPressed(int key) {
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
        matrix = keys | clickedShifts | clickedKeys;
        if (keys != hostKeys) {
            hostKeys = keys;
            hostKeysListener.accept(numbers(keys));
        }
    }

    private static Set<Integer> numbers(long keys) {
        Set<Integer> numbers = new TreeSet<>();
        for (int key = 0; key < HALF_ROWS * KEYS_IN_HALF_ROW; key++) {
            if ((keys & mask(key)) != 0) {
                numbers.add(key);
            }
        }
        return numbers;
    }
}
