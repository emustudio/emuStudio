/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.plugins.device.pcpic.api.PicContext;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

import java.awt.event.KeyEvent;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * XT keyboard: host, on-screen and scripted input feeding the scan-code latch on PPI port A,
 * acknowledged through PPI port B.
 */
final class XtKeyboard implements XtKeyboardContext {
    private static final int CLOCK = 0x40, CLEAR = 0x80, BREAK = 0x80;
    private static final int BUFFER_SIZE = 64;
    private static final int[] SCAN_CODES = scanCodes();
    private static final String SHIFTED = "~!@#$%^&*()_+{}|:\"<>?";
    private static final String UNSHIFTED = "`1234567890-=[]\\;',./";

    private final Deque<Integer> waiting = new ArrayDeque<>();
    private final Map<Integer, Integer> hostKeys = new LinkedHashMap<>();
    private final Set<Integer> overlayKeys = new LinkedHashSet<>();
    private PicContext pic;
    private int resetCycles, keyCycles;
    private int portB, latch, clockLow, selfTest, untilKey;
    private boolean full;
    private byte[] script = new byte[0];
    private int scriptIndex;
    private long scriptDelay, elapsed;

    private static int hostKey(KeyEvent event, int scan) {
        int location = event.getKeyLocation();
        // A keypad key can change its host key code when Num Lock changes while it is held.
        int code = location == KeyEvent.KEY_LOCATION_NUMPAD ? scan : event.getKeyCode();
        return (code << 3) | location;
    }

    /**
     * Translate ASCII text into keystrokes; C-style escapes type control keys and {@code \xHH} sends a raw scan code.
     */
    static byte[] readScript(Path path) throws IOException {
        String text;
        try {
            text = Files.readString(path, StandardCharsets.US_ASCII);
        } catch (CharacterCodingException error) {
            throw new IOException(path + " must contain ASCII text", error);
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
        int key;
        boolean shift = false;
        switch (character) {
            case '\r':
            case '\n':
                key = KeyEvent.VK_ENTER;
                break;
            case '\t':
                key = KeyEvent.VK_TAB;
                break;
            case '\b':
                key = KeyEvent.VK_BACK_SPACE;
                break;
            case '\u001b':
                key = KeyEvent.VK_ESCAPE;
                break;
            default:
                if (character < ' ' || character > '~') throw invalid(path, position, "unsupported ASCII character");
                int shiftedIndex = SHIFTED.indexOf(character);
                shift = shiftedIndex >= 0 || (character >= 'A' && character <= 'Z');
                key = KeyEvent.getExtendedKeyCodeForChar(shiftedIndex >= 0 ? UNSHIFTED.charAt(shiftedIndex) : character);
        }

        int scan = scanCode(key);
        int shiftScan = scanCode(KeyEvent.VK_SHIFT);
        if (shift) codes.write(shiftScan);
        codes.write(scan);
        codes.write(scan | BREAK);
        if (shift) codes.write(shiftScan | BREAK);
    }

    private static IOException invalid(Path path, int position, String reason) {
        return new IOException(path + " at character " + (position + 1) + " - " + reason);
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

    @Override
    public String getName() {
        return "IBM XT keyboard";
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
    public synchronized void keyPressed(KeyEvent event) {
        if (pic == null) return;
        int scan = scanCode(event);
        if (scan != 0) {
            boolean alreadyHeld = isHeld(scan);
            boolean repeated = hostKeys.putIfAbsent(hostKey(event, scan), scan) != null;
            if (!alreadyHeld || repeated) enqueue(scan);
            event.consume();
        }
    }

    @Override
    public synchronized void keyReleased(KeyEvent event) {
        Integer scan = hostKeys.remove(hostKey(event, scanCode(event)));
        if (scan != null) {
            releaseIfUnheld(scan);
            event.consume();
        }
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
        Set<Integer> held = new LinkedHashSet<>(hostKeys.values());
        held.addAll(overlayKeys);
        hostKeys.clear();
        overlayKeys.clear();
        held.forEach(scan -> enqueue(scan | BREAK));
    }

    private boolean isHeld(int scan) {
        return hostKeys.containsValue(scan) || overlayKeys.contains(scan);
    }

    private void releaseIfUnheld(int scan) {
        if (!isHeld(scan)) enqueue(scan | BREAK);
    }
}
