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
package net.emustudio.application.automation;

import net.emustudio.emulib.application.Console;
import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class SharedConsoleTest {
    private final ExecutorService executor = Executors.newCachedThreadPool();

    @After
    public void tearDown() {
        executor.shutdownNow();
    }

    @Test
    public void testEveryPluginReadsTheWholeInput() throws Exception {
        SharedConsole shared = new SharedConsole(input("hello\nworld\n"), new ByteArrayOutputStream());
        Console first = shared.forPlugin();
        Console second = shared.forPlugin();

        assertEquals("hello\nworld\n", readAll(first.in()));
        assertEquals("hello\nworld\n", readAll(second.in()));
        assertEquals("hello\nworld\n", readAll(shared.forPlugin().in()));
        assertSame(first.in(), first.in());
    }

    @Test
    public void testReadWaitsForInput() throws Exception {
        PipedOutputStream keyboard = new PipedOutputStream();
        SharedConsole shared = new SharedConsole(new PipedInputStream(keyboard), new ByteArrayOutputStream());
        Console early = shared.forPlugin();

        Future<String> earlyInput = executor.submit(() -> readAll(early.in()));
        keyboard.write("abc".getBytes(StandardCharsets.UTF_8));
        Thread.sleep(50);
        assertFalse(earlyInput.isDone());
        keyboard.close();

        assertEquals("abc", earlyInput.get(5, TimeUnit.SECONDS));
        assertEquals("abc", readAll(shared.forPlugin().in()));
    }

    @Test
    public void testInputBecomesAvailableWithoutReading() throws Exception {
        SharedConsole shared = new SharedConsole(input("abc"), new ByteArrayOutputStream());
        InputStream polling = shared.forPlugin().in();

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (polling.available() < 3 && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(3, polling.available());
    }

    @Test
    public void testClosingEndsOnlyTheStreamOfOnePlugin() throws Exception {
        PipedOutputStream keyboard = new PipedOutputStream();
        SharedConsole shared = new SharedConsole(new PipedInputStream(keyboard), new ByteArrayOutputStream());
        Console closing = shared.forPlugin();
        Console reading = shared.forPlugin();

        Future<Integer> waiting = executor.submit(() -> closing.in().read());
        Thread.sleep(50);
        closing.in().close();

        assertEquals(-1, (int) waiting.get(5, TimeUnit.SECONDS));
        keyboard.write('x');
        keyboard.close();
        assertEquals("x", readAll(reading.in()));
    }

    @Test
    public void testPluginsWriteToOneOutput() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        SharedConsole shared = new SharedConsole(input(""), output);
        Console first = shared.forPlugin();
        Console second = shared.forPlugin();

        first.out().write("ab".getBytes(StandardCharsets.UTF_8));
        first.out().close();
        second.out().write('c');

        assertEquals("abc", output.toString(StandardCharsets.UTF_8));
    }

    private static InputStream input(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String readAll(InputStream input) throws IOException {
        return new String(input.readAllBytes(), StandardCharsets.UTF_8);
    }
}
