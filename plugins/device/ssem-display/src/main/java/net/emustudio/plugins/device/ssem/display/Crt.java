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
package net.emustudio.plugins.device.ssem.display;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextScreen;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * Picture of the memory on the CRT: 32 lines of 32 bits, bit 0 on the left.
 * <p>
 * A character of the screen shows two lines: its upper half (the foreground of {@value #UPPER_HALF}) is an even line, and
 * its lower half (the background) is the next line. So the screen has 32 columns and 16 rows, and the dots are square.
 */
@ThreadSafe
public class Crt {
    public static final int LINES = 32;
    public static final int COLUMNS = 32;
    public static final int ROWS = LINES / 2;
    public static final char UPPER_HALF = '\u2580';
    public static final int COLOR_ON = 0x33FF33;
    public static final int COLOR_OFF = 0x1C2E1C;

    private final MemoryContext<Byte> memory;
    @GuardedBy("this")
    private TextScreen screen;

    public Crt(MemoryContext<Byte> memory) {
        this.memory = Objects.requireNonNull(memory);
    }

    /**
     * Shows the picture on a screen from now on.
     *
     * @param screen screen with {@value #COLUMNS} columns and {@value #ROWS} rows
     */
    public synchronized void attach(TextScreen screen) {
        this.screen = Objects.requireNonNull(screen);
        screen.cursorVisible(false);
        draw(0, LINES - 1);
    }

    /**
     * Draws the lines which contain the changed memory cells. It is a memory listener.
     *
     * @param fromCell first changed cell
     * @param toCell   last changed cell, inclusive
     */
    public void memoryChanged(int fromCell, int toCell) {
        draw(Math.max(0, fromCell) / 4, Math.min(LINES * 4 - 1, toCell) / 4);
    }

    /**
     * Draws the whole picture again.
     */
    public void redraw() {
        draw(0, LINES - 1);
    }

    /**
     * Tells whether a dot is lit.
     *
     * @param line line (row of dots)
     * @param bit  bit (column)
     * @return true if the bit is 1
     */
    public boolean isOn(int line, int bit) {
        return ((readLine(line) >>> bit) & 1) == 1;
    }

    /**
     * Returns the picture as text: a line number and 32 characters for each line, {@code #} for 1 and {@code .} for 0.
     *
     * @return text with 32 lines
     */
    public String toText() {
        StringBuilder text = new StringBuilder();
        for (int line = 0; line < LINES; line++) {
            int word = readLine(line);
            text.append(String.format("%02d ", line));
            for (int bit = 0; bit < COLUMNS; bit++) {
                text.append(((word >>> bit) & 1) == 1 ? '#' : '.');
            }
            text.append('\n');
        }
        return text.toString();
    }

    private synchronized void draw(int fromLine, int toLine) {
        if (screen == null) {
            return;
        }
        for (int row = fromLine / 2; row <= toLine / 2; row++) {
            int upper = readLine(row * 2);
            int lower = readLine(row * 2 + 1);
            for (int bit = 0; bit < COLUMNS; bit++) {
                TextAttributes attributes = TextAttributes.DEFAULT
                        .withForeground(color(upper, bit))
                        .withBackground(color(lower, bit));
                screen.put(bit, row, UPPER_HALF, attributes);
            }
        }
    }

    private static int color(int word, int bit) {
        return ((word >>> bit) & 1) == 1 ? COLOR_ON : COLOR_OFF;
    }

    private int readLine(int line) {
        Byte[] word = new Byte[4];
        for (int i = 0; i < word.length; i++) {
            word[i] = memory.peek(line * 4 + i);
        }
        return Numbers.readInt(word, Numbers.Strategy.REVERSE_BITS);
    }
}
