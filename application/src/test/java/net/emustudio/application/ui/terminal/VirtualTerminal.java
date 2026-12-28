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
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import com.googlecode.lanterna.screen.TerminalScreen;
import com.googlecode.lanterna.terminal.virtual.DefaultVirtualTerminal;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.fail;

/**
 * A display drawing to an in-memory terminal, with keys typed by the test.
 */
final class VirtualTerminal {
    private static final long TIMEOUT_MILLIS = 5000;

    private final CountingTerminal terminal = new CountingTerminal();
    private long typed;
    final TerminalDisplay display;

    VirtualTerminal() throws IOException {
        TerminalScreen screen = new TerminalScreen(terminal);
        screen.startScreen();
        display = new TerminalDisplay(screen);
    }

    void type(String text) {
        for (char c : text.toCharArray()) {
            press(new KeyStroke(c, false, false));
        }
    }

    void press(KeyType key) {
        press(new KeyStroke(key));
    }

    /**
     * Types a key and waits until the display handled it.
     */
    void press(KeyStroke key) {
        terminal.addInput(key);
        typed++;
        long end = System.currentTimeMillis() + TIMEOUT_MILLIS;
        while (terminal.polled.get() < typed && System.currentTimeMillis() < end) {
            Thread.onSpinWait();
        }
        display.sync();
    }

    void awaitText(String text) throws InterruptedException {
        long end = System.currentTimeMillis() + TIMEOUT_MILLIS;
        while (!text().contains(text)) {
            if (System.currentTimeMillis() > end) {
                fail("No \"" + text + "\" on the screen:\n" + text());
            }
            Thread.sleep(10);
        }
    }

    static void await(BooleanSupplier condition) throws InterruptedException {
        long end = System.currentTimeMillis() + TIMEOUT_MILLIS;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > end) {
                fail("Timed out");
            }
            Thread.sleep(10);
        }
    }

    String text() {
        TerminalSize size = terminal.getTerminalSize();
        StringBuilder text = new StringBuilder();
        for (int row = 0; row < size.getRows(); row++) {
            for (int column = 0; column < size.getColumns(); column++) {
                text.append(terminal.getCharacter(column, row).getCharacterString());
            }
            text.append('\n');
        }
        return text.toString();
    }

    /**
     * Returns the foreground color of the second character of a text on the screen.
     */
    TextColor foregroundOf(String text) {
        String[] rows = text().split("\n");
        for (int row = 0; row < rows.length; row++) {
            int column = rows[row].indexOf(text);
            if (column >= 0) {
                return terminal.getCharacter(column + 1, row).getForegroundColor();
            }
        }
        throw new AssertionError("No \"" + text + "\" on the screen");
    }

    private static final class CountingTerminal extends DefaultVirtualTerminal {
        private final AtomicLong polled = new AtomicLong();

        CountingTerminal() {
            super(new TerminalSize(100, 36));
        }

        @Override
        public synchronized KeyStroke pollInput() {
            KeyStroke key = super.pollInput();
            if (key != null) {
                polled.incrementAndGet();
            }
            return key;
        }
    }
}
