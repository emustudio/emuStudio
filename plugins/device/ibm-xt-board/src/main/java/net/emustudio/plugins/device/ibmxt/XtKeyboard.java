/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static net.emustudio.emulib.ui.Key.Code.*;

/**
 * XT keyboard: host, on-screen and scripted input feeding the scan-code latch on PPI port A,
 * acknowledged through PPI port B.
 */
final class XtKeyboard implements XtKeyboardContext {
    private static final int CLOCK = 0x40, CLEAR = 0x80, BREAK = 0x80;
    private static final int RIGHT_SHIFT = 0x36;
    private static final int SECOND_KEY = 0x100;
    private static final int BUFFER_SIZE = 64;
    private static final Map<Key.Code, Integer> SCAN_CODES = scanCodes();
    private static final String SHIFTED = "~!@#$%^&*()_+{}|:\"<>?";
    private static final String UNSHIFTED = "`1234567890-=[]\\;',./";

    private final Deque<Integer> waiting = new ArrayDeque<>();
    // Scan codes, because a keypad key can change its host code when Num Lock changes while it is held. If the host has two
    // keys for one XT key, the other one has also SECOND_KEY.
    private final Set<Integer> hostKeys = new LinkedHashSet<>();
    private final Set<Integer> overlayKeys = new LinkedHashSet<>();
    private PicContext pic;
    private int resetCycles, keyCycles;
    private int portB, latch, clockLow, selfTest, untilKey;
    private boolean full;
    private byte[] script = new byte[0];
    private int scriptIndex;
    private long scriptDelay, elapsed;

    /**
     * Translate ASCII text into keystrokes; C-style escapes type control keys and {@code \xHH} sends a raw scan code.
     */
    static byte[] readScript(Path path) throws IOException {
        String text;
        try {
            text = Files.readString(path, StandardCharsets.US_ASCII);
        } catch (CharacterCodingException error) {
            throw new IOException(path + " - only ASCII text is allowed", error);
        }

        ByteArrayOutputStream codes = new ByteArrayOutputStream();
        for (int i = 0; i < text.length(); i++) {
            int position = i;
            char character = text.charAt(i);
            if (character == '\r' && text.startsWith("\n", i + 1)) continue;
            if (character == '\\') {
                if (++i == text.length()) throw invalid(path, position, "unfinished escape");
                char escape = text.charAt(i);
                if (escape == 'x') {
                    int high = i + 2 < text.length() ? Character.digit(text.charAt(i + 1), 16) : -1;
                    int low = i + 2 < text.length() ? Character.digit(text.charAt(i + 2), 16) : -1;
                    if (high < 0 || low < 0) throw invalid(path, position, "expected two hexadecimal digits after \\x");
                    codes.write((high << 4) | low);
                    i += 2;
                    continue;
                }
                int index = "\\btnre".indexOf(escape);
                if (index < 0) throw invalid(path, position, "unknown escape \\" + escape);
                character = "\\\b\t\n\r\u001b".charAt(index);
            }
            type(codes, character, path, position);
        }
        return codes.toByteArray();
    }

    private static void type(ByteArrayOutputStream codes, char character, Path path, int position) throws IOException {
        Key.Code key;
        boolean shift = false;
        switch (character) {
            case '\r':
            case '\n':
                key = ENTER;
                break;
            case '\t':
                key = TAB;
                break;
            case '\b':
                key = BACKSPACE;
                break;
            case '\u001b':
                key = ESCAPE;
                break;
            default:
                if (character < ' ' || character > '~') throw invalid(path, position, "unsupported ASCII character");
                int shiftedIndex = SHIFTED.indexOf(character);
                shift = shiftedIndex >= 0 || (character >= 'A' && character <= 'Z');
                key = Key.of(shiftedIndex >= 0 ? UNSHIFTED.charAt(shiftedIndex) : character).getCode();
        }

        int scan = scanCode(key);
        int shiftScan = scanCode(SHIFT);
        if (shift) codes.write(shiftScan);
        codes.write(scan);
        codes.write(scan | BREAK);
        if (shift) codes.write(shiftScan | BREAK);
    }

    private static IOException invalid(Path path, int position, String reason) {
        return new IOException(path + " at character " + (position + 1) + " - " + reason);
    }

    /**
     * Returns the make code of a key of the host, or 0 if the XT keyboard does not have it.
     */
    static int scanCode(Key.Code key) {
        return SCAN_CODES.getOrDefault(key, 0);
    }

    private static Map<Key.Code, Integer> scanCodes() {
        Map<Key.Code, Integer> codes = new EnumMap<>(Key.Code.class);
        String[] rows = {"1234567890-=", "QWERTYUIOP[]", "ASDFGHJKL;'", "ZXCVBNM,./"};
        int[] starts = {2, 0x10, 0x1e, 0x2c};
        for (int row = 0; row < rows.length; row++) {
            for (int i = 0; i < rows[row].length(); i++) {
                codes.put(Key.of(rows[row].charAt(i)).getCode(), starts[row] + i);
            }
        }
        Key.Code[] functions = {F1, F2, F3, F4, F5, F6, F7, F8, F9, F10};
        for (int i = 0; i < functions.length; i++) codes.put(functions[i], 0x3b + i);
        // From 47h, by rows of the keypad. Other keys with the same meaning share its codes.
        Key.Code[] keypad = {NUMPAD_7, NUMPAD_8, NUMPAD_9, NUMPAD_SUBTRACT, NUMPAD_4, NUMPAD_5, NUMPAD_6, NUMPAD_ADD,
                NUMPAD_1, NUMPAD_2, NUMPAD_3, NUMPAD_0, NUMPAD_DECIMAL};
        for (int i = 0; i < keypad.length; i++) codes.put(keypad[i], 0x47 + i);
        codes.put(HOME, 0x47);
        codes.put(UP, 0x48);
        codes.put(PAGE_UP, 0x49);
        codes.put(LEFT, 0x4b);
        codes.put(RIGHT, 0x4d);
        codes.put(END, 0x4f);
        codes.put(DOWN, 0x50);
        codes.put(PAGE_DOWN, 0x51);
        codes.put(INSERT, 0x52);
        codes.put(DELETE, 0x53);
        codes.put(ESCAPE, 0x01);
        codes.put(BACKSPACE, 0x0e);
        codes.put(TAB, 0x0f);
        codes.put(ENTER, 0x1c);
        codes.put(NUMPAD_ENTER, 0x1c);
        codes.put(CTRL, 0x1d);
        codes.put(BACK_QUOTE, 0x29);
        codes.put(SHIFT, 0x2a);
        codes.put(BACK_SLASH, 0x2b);
        codes.put(NUMPAD_MULTIPLY, 0x37);
        codes.put(PRINT_SCREEN, 0x37);
        codes.put(ALT, 0x38);
        codes.put(ALT_GRAPH, 0x38);
        codes.put(SPACE, 0x39);
        codes.put(CAPS_LOCK, 0x3a);
        codes.put(NUM_LOCK, 0x45);
        codes.put(SCROLL_LOCK, 0x46);
        return codes;
    }

    /**
     * Connect the IRQ 1 line; a null PIC disconnects the keyboard and ignores further key input.
     */
    synchronized void connect(PicContext pic, int frequencyKhz) {
        this.pic = pic;
        resetCycles = frequencyKhz * 6;
        keyCycles = frequencyKhz * 2;
        hostKeys.clear();
        overlayKeys.clear();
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
        if ((portB & CLEAR) != 0 && (value & CLEAR) == 0) {
            // The keyboard sends the next code by bits. A BIOS can enable interrupts before it processes the last code.
            untilKey = Math.max(untilKey, keyCycles);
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

    @Override
    public synchronized boolean keyChanged(KeyEvent event) {
        int hostKey = hostKey(event);
        int scan = hostKey & ~SECOND_KEY;
        if (pic == null || scan == 0) return false;
        if (event.isPressed()) {
            boolean alreadyHeld = isHeld(scan);
            boolean repeated = !hostKeys.add(hostKey);
            if (!alreadyHeld || repeated) enqueue(scan);
            return true;
        }
        if (!hostKeys.remove(hostKey)) return false;
        releaseIfUnheld(scan);
        return true;
    }

    private static int hostKey(KeyEvent event) {
        Key.Code code = event.getKey().getCode();
        if (code == SHIFT && event.isRight()) return RIGHT_SHIFT;
        int scan = scanCode(code);
        boolean second = event.isRight() || code == ALT_GRAPH || code == NUMPAD_ENTER || code == PRINT_SCREEN;
        return second && scan != 0 ? scan | SECOND_KEY : scan;
    }

    @Override
    public synchronized void focusLost() {
        Set<Integer> held = clearHostKeys();
        if (pic != null) held.forEach(this::releaseIfUnheld);
    }

    @Override
    public synchronized void setOverlayKey(int scan, boolean down) {
        if (pic == null) return;
        if (down) {
            boolean alreadyHeld = isHeld(scan);
            overlayKeys.add(scan);
            if (!alreadyHeld) enqueue(scan);
        } else if (overlayKeys.remove(scan)) {
            releaseIfUnheld(scan);
        }
    }

    @Override
    public synchronized void releaseKeys() {
        if (pic == null) return;
        Set<Integer> held = clearHostKeys();
        held.addAll(overlayKeys);
        overlayKeys.clear();
        held.forEach(scan -> enqueue(scan | BREAK));
    }

    @Override
    public synchronized Set<Integer> getHostKeys() {
        Set<Integer> scans = new LinkedHashSet<>();
        hostKeys.forEach(hostKey -> scans.add(hostKey & ~SECOND_KEY));
        return scans;
    }

    private Set<Integer> clearHostKeys() {
        Set<Integer> scans = getHostKeys();
        hostKeys.clear();
        return scans;
    }

    private boolean isHeld(int scan) {
        return hostKeys.contains(scan) || hostKeys.contains(scan | SECOND_KEY) || overlayKeys.contains(scan);
    }

    private void releaseIfUnheld(int scan) {
        if (!isHeld(scan)) enqueue(scan | BREAK);
    }
}
