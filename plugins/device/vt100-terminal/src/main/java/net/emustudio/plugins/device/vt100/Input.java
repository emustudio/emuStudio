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
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.plugin.device.DeviceContext.ReadState;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Input of the terminal: bytes from the keyboard, a file or the console.
 * <p>
 * A file is read whole, so the input ends after its last byte. The console ends when the standard input does. The
 * keyboard does not end, unless the user presses Ctrl+D.
 */
@ThreadSafe
public class Input {
    private final Queue<Byte> bytes = new ConcurrentLinkedQueue<>();
    private final Path file;
    private final boolean console;
    private final Runnable onInput;
    private volatile boolean ended;

    /**
     * Creates the input. The keyboard can be used with any source.
     *
     * @param file    file to read, or null
     * @param console whether the console is read, see {@link #readConsole(InputStream)}
     * @param onInput called after new bytes come or the input ends, on the thread which brings them
     */
    public Input(Path file, boolean console, Runnable onInput) {
        this.file = file;
        this.console = console;
        this.onInput = onInput;
    }

    /**
     * Starts again: the file is read from the beginning, and keys which were not read yet are forgotten. The console
     * cannot be read twice, so its bytes are kept.
     *
     * @throws IOException if the file cannot be read; the input is empty and ended then
     */
    public void reset() throws IOException {
        if (console) {
            return;
        }
        bytes.clear();
        ended = false;
        if (file != null) {
            ended = true;
            byte[] content = Files.readAllBytes(file);
            for (byte b : content) {
                bytes.add(b);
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
                bytes.add((byte) b);
                onInput.run();
            }
            ended = true;
            onInput.run();
        } catch (InterruptedIOException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Adds the byte of a pressed key. Ctrl+D ends the input until the next reset.
     *
     * @param event key event
     * @return true if the key was used
     */
    public boolean keyChanged(KeyEvent event) {
        if (!event.isPressed()) {
            return false;
        }
        Key key = event.getKey();
        if (key.isCtrl() && !key.isAlt() && key.getCode() == Key.Code.D) {
            ended = true;
            onInput.run();
            return true;
        }
        int value = toByte(event);
        if (value < 0) {
            return false;
        }
        bytes.add((byte) value);
        onInput.run();
        return true;
    }

    /**
     * Tells whether a byte can be read.
     *
     * @return state of the input
     */
    public ReadState getReadState() {
        boolean noMoreBytes = ended; // must be read first; the last byte can come just before the end
        if (!bytes.isEmpty()) {
            return ReadState.READY;
        }
        return noMoreBytes ? ReadState.ENDED : ReadState.WAITING;
    }

    /**
     * Reads a byte.
     *
     * @return next byte, or 0 if there is none
     */
    public byte read() {
        Byte value = bytes.poll();
        return (value == null) ? 0 : value;
    }

    private static int toByte(KeyEvent event) {
        Key key = event.getKey();
        switch (key.getCode()) {
            case ENTER:
            case NUMPAD_ENTER:
                return '\n';
            case BACKSPACE:
                return '\b';
            case TAB:
                return '\t';
            case ESCAPE:
                return 0x1B;
            case DELETE:
                return 0x7F;
            default:
                break;
        }
        char character = event.getCharacter();
        if (key.isCtrl() && !key.isAlt()) {
            if (key.getCode() == Key.Code.SPACE) {
                return 0;
            }
            if (key.getCode().compareTo(Key.Code.A) >= 0 && key.getCode().compareTo(Key.Code.Z) <= 0) {
                return key.getCode().ordinal() - Key.Code.A.ordinal() + 1;
            }
            return -1;
        }
        if (character == KeyEvent.NO_CHARACTER || character > 0xFF) {
            return -1;
        }
        return character;
    }
}
