/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.plugins.device.pcpic.api.PicContext;

import java.awt.event.KeyEvent;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * XT scan-code latch on PPI A, acknowledged through PPI B.
 */
final class XtKeyboard {
    private static final int CLOCK = 0x40, CLEAR = 0x80;
    private static final int[] SCAN_CODES = scanCodes();
    private static final int BUFFER_SIZE = 64;

    private final PicContext pic;
    private final int resetCycles, keyCycles;
    private final Deque<Integer> waiting = new ArrayDeque<>();
    private int portB, latch, clockLow, selfTest, untilKey;
    private boolean full;
    private byte[] script = new byte[0];
    private int scriptIndex;
    private long scriptDelay, elapsed;

    XtKeyboard(PicContext pic, int frequencyKhz) {
        this.pic = pic;
        resetCycles = frequencyKhz * 6;
        keyCycles = frequencyKhz * 2;
    }

    synchronized void setScript(byte[] codes, long delay) {
        script = codes;
        scriptDelay = delay;
    }

    synchronized void reset() {
        waiting.clear();
        portB = latch = clockLow = selfTest = untilKey = scriptIndex = 0;
        elapsed = 0;
        full = false;
    }

    synchronized void enqueue(int scanCode) {
        if (scanCode != 0 && waiting.size() < BUFFER_SIZE) waiting.addLast(scanCode);
    }

    synchronized void control(int value) {
        if ((value & CLEAR) != 0) {
            full = false;
            latch = 0;
        }
        if ((value & CLOCK) != 0 && (portB & CLOCK) == 0) {
            if (clockLow >= resetCycles) {
                full = false;
                latch = 0;
                selfTest = keyCycles;
            }
            clockLow = 0;
        }
        portB = value;
    }

    synchronized int read() {
        return latch;
    }

    synchronized void advance(int cycles) {
        elapsed += cycles;
        if ((portB & CLOCK) == 0) {
            clockLow = Math.min(resetCycles, clockLow + cycles);
            return;
        }
        if (selfTest > 0) {
            selfTest -= cycles;
            if (selfTest <= 0) waiting.addFirst(0xaa);
        }
        untilKey = Math.max(0, untilKey - cycles);
        if ((portB & CLEAR) != 0 || full || untilKey != 0) return;
        if (!waiting.isEmpty()) {
            latch = waiting.removeFirst();
        } else if (elapsed >= scriptDelay && scriptIndex < script.length) {
            latch = script[scriptIndex++] & 0xff;
            untilKey = keyCycles * 10;
        } else {
            return;
        }
        full = true;
        pic.raise(1);
    }

    static int scanCode(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.VK_SHIFT && event.getKeyLocation() == KeyEvent.KEY_LOCATION_RIGHT) {
            return 0x36;
        }
        return scanCode(event.getKeyCode());
    }

    static int scanCode(int key) {
        switch (key) {
            case KeyEvent.VK_SHIFT:
                return 0x2a;
            case KeyEvent.VK_CONTROL:
                return 0x1d;
            case KeyEvent.VK_ALT:
            case KeyEvent.VK_ALT_GRAPH:
                return 0x38;
            case KeyEvent.VK_MULTIPLY:
            case KeyEvent.VK_PRINTSCREEN:
                return 0x37;
            default:
                return key >= 0 && key < SCAN_CODES.length ? SCAN_CODES[key] : 0;
        }
    }

    private static int[] scanCodes() {
        int[] codes = new int[256];
        String[] rows = {"1234567890-=", "QWERTYUIOP[]", "ASDFGHJKL;'", "ZXCVBNM,./"};
        int[] starts = {2, 0x10, 0x1e, 0x2c};
        for (int row = 0; row < rows.length; row++) {
            for (int i = 0; i < rows[row].length(); i++) {
                int key = KeyEvent.getExtendedKeyCodeForChar(rows[row].charAt(i));
                codes[key] = starts[row] + i;
            }
        }
        for (int i = 0; i < 10; i++) codes[KeyEvent.VK_F1 + i] = 0x3b + i;
        int[] keypad = {0x52, 0x4f, 0x50, 0x51, 0x4b, 0x4c, 0x4d, 0x47, 0x48, 0x49};
        for (int i = 0; i < keypad.length; i++) codes[KeyEvent.VK_NUMPAD0 + i] = keypad[i];
        codes[KeyEvent.VK_ESCAPE] = 0x01;
        codes[KeyEvent.VK_BACK_SPACE] = 0x0e;
        codes[KeyEvent.VK_TAB] = 0x0f;
        codes[KeyEvent.VK_ENTER] = 0x1c;
        codes[KeyEvent.VK_BACK_QUOTE] = 0x29;
        codes[KeyEvent.VK_BACK_SLASH] = 0x2b;
        codes[KeyEvent.VK_SPACE] = 0x39;
        codes[KeyEvent.VK_CAPS_LOCK] = 0x3a;
        codes[KeyEvent.VK_NUM_LOCK] = 0x45;
        codes[KeyEvent.VK_SCROLL_LOCK] = 0x46;
        codes[KeyEvent.VK_HOME] = 0x47;
        codes[KeyEvent.VK_UP] = codes[KeyEvent.VK_KP_UP] = 0x48;
        codes[KeyEvent.VK_PAGE_UP] = 0x49;
        codes[KeyEvent.VK_SUBTRACT] = 0x4a;
        codes[KeyEvent.VK_LEFT] = codes[KeyEvent.VK_KP_LEFT] = 0x4b;
        codes[KeyEvent.VK_CLEAR] = 0x4c;
        codes[KeyEvent.VK_RIGHT] = codes[KeyEvent.VK_KP_RIGHT] = 0x4d;
        codes[KeyEvent.VK_ADD] = 0x4e;
        codes[KeyEvent.VK_END] = 0x4f;
        codes[KeyEvent.VK_DOWN] = codes[KeyEvent.VK_KP_DOWN] = 0x50;
        codes[KeyEvent.VK_PAGE_DOWN] = 0x51;
        codes[KeyEvent.VK_INSERT] = 0x52;
        codes[KeyEvent.VK_DELETE] = codes[KeyEvent.VK_DECIMAL] = 0x53;
        return codes;
    }
}
