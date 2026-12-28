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
package net.emustudio.plugins.device.adm3a;

import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Queue;

/**
 * Input of the terminal: bytes from the keyboard, and a script from a file or the console.
 * <p>
 * Keys are ready at once. A program checks the input also while it prints or works, e.g. CP/M stops a listing or a
 * copy if a key is pressed. So a byte of the script is "typed" only when the program waits for it: after
 * {@link #pollsBeforeTyping} status reads in a row, without printing or reading a byte in between.
 * <p>
 * A file is read whole, so the script ends after its last byte. The console ends when the standard input does. The
 * keyboard does not end.
 */
@ThreadSafe
public class Input {
    public static final int STATUS_READY = 1;
    public static final int STATUS_ENDED = 2;
    public static final int DEFAULT_POLLS_BEFORE_TYPING = 1000;

    private static final int CR = 0x0D;

    @GuardedBy("this")
    private final Queue<Byte> keys = new ArrayDeque<>();
    @GuardedBy("this")
    private final Queue<Byte> script = new ArrayDeque<>();
    private final Path file;
    private final boolean console;
    private final int pollsBeforeTyping;
    private final Runnable onInput;
    @GuardedBy("this")
    private boolean ended;
    @GuardedBy("this")
    private boolean typed; // the first byte of the script can be read
    @GuardedBy("this")
    private int polls;

    /**
     * Creates the input. The keyboard can be used with any script.
     *
     * @param file              file with the script, or null
     * @param console           whether the console is the script, see {@link #readConsole(InputStream)}
     * @param pollsBeforeTyping status reads before a byte of the script is typed
     * @param onInput           called after new bytes come or the script ends, on the thread which brings them
     */
    public Input(Path file, boolean console, int pollsBeforeTyping, Runnable onInput) {
        this.file = file;
        this.console = console;
        this.pollsBeforeTyping = pollsBeforeTyping;
        this.onInput = onInput;
    }

    /**
     * Starts again: the file is read from the beginning, and keys which were not read yet are forgotten. The console
     * cannot be read twice, so its bytes are kept.
     *
     * @throws IOException if the file cannot be read; the script is empty and ended then
     */
    public void reset() throws IOException {
        synchronized (this) {
            keys.clear();
            polls = 0;
            typed = false;
            if (console) {
                return;
            }
            script.clear();
            ended = (file != null);
        }
        if (file != null) {
            byte[] content = Files.readAllBytes(file);
            synchronized (this) {
                for (byte b : content) {
                    script.add(b);
                }
            }
            onInput.run();
        }
    }

    /**
     * Reads the console until it ends. It runs in its own thread, because reading blocks.
     *
     * @param stream standard input
     * @throws IOException if the console cannot be read
     */
    public void readConsole(InputStream stream) throws IOException {
        try {
            for (int b = stream.read(); b != -1; b = stream.read()) {
                synchronized (this) {
                    script.add((byte) b);
                }
                onInput.run();
            }
            synchronized (this) {
                ended = true;
            }
            onInput.run();
        } catch (InterruptedIOException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Adds a byte as if a key was pressed.
     *
     * @param value byte
     */
    public void addKey(byte value) {
        synchronized (this) {
            keys.add(value);
        }
        onInput.run();
    }

    /**
     * Returns the status of the input. It counts as a poll of the program which waits for the script.
     *
     * @return {@link #STATUS_READY} if a byte can be read, {@link #STATUS_ENDED} if the script ended and no key is
     * pressed, or 0 if the input waits for more bytes
     */
    public synchronized int getStatus() {
        if (!keys.isEmpty()) {
            return STATUS_READY;
        }
        if (!script.isEmpty()) {
            if (!typed && ++polls >= pollsBeforeTyping) {
                typed = true;
            }
            return typed ? STATUS_READY : 0;
        }
        return ended ? STATUS_ENDED : 0;
    }

    /**
     * Reads a byte: a key first, then a typed byte of the script.
     *
     * @return next byte, or 0 if there is none
     */
    public synchronized byte read() {
        polls = 0;
        Byte value = keys.poll();
        if (value == null && typed) {
            typed = false;
            value = script.poll();
        }
        return (value == null) ? 0 : value;
    }

    /**
     * Tells that the program printed something, so it does not wait for the script now.
     */
    public synchronized void printed() {
        polls = 0;
    }

    /**
     * Converts a pressed key to a byte, as the ADM-3A keyboard sends it.
     *
     * @param event key event
     * @return byte, or -1 if the key does not send any or it was released
     */
    static int toByte(KeyEvent event) {
        if (!event.isPressed()) {
            return -1;
        }
        Key key = event.getKey();
        switch (key.getCode()) {
            case ENTER:
            case NUMPAD_ENTER:
                return CR;
            case BACKSPACE:
                return 0x08;
            case TAB:
                return 0x09;
            case ESCAPE:
                return 0x1B;
            case DELETE:
                return 0x7F;
            case LEFT:
                return 0x08;
            case DOWN:
                return 0x0A;
            case UP:
                return 0x0B;
            case RIGHT:
                return 0x0C;
            default:
                break;
        }
        char character = event.getCharacter();
        if (key.isCtrl() && !key.isAlt()) {
            return toControl(key.getCode(), character);
        }
        if (character == KeyEvent.NO_CHARACTER || character > 0x7F) {
            return -1;
        }
        return character;
    }

    private static int toControl(Key.Code code, char character) {
        if (code.compareTo(Key.Code.A) >= 0 && code.compareTo(Key.Code.Z) <= 0) {
            return code.ordinal() - Key.Code.A.ordinal() + 1;
        }
        switch (code) {
            case SPACE:
            case DIGIT_2:
                return 0;
            case OPEN_BRACKET:
                return 0x1B;
            case BACK_SLASH:
                return 0x1C;
            case CLOSE_BRACKET:
                return 0x1D;
            case DIGIT_6:
                return 0x1E;
            case MINUS:
                return 0x1F;
            default:
                return (character >= 0x40 && character <= 0x5F) ? character - 0x40 : -1;
        }
    }
}
