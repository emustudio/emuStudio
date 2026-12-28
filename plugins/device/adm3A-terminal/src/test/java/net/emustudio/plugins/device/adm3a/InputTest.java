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

import net.emustudio.emulib.plugin.device.DeviceContext.ReadState;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;

public class InputTest {
    private static final int POLLS = 3;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Input script(String content) throws Exception {
        Path file = folder.newFile().toPath();
        Files.writeString(file, content);
        Input input = new Input(file, false, POLLS, () -> {
        });
        input.reset();
        return input;
    }

    private static Input keyboard() throws Exception {
        Input input = new Input(null, false, POLLS, () -> {
        });
        input.reset();
        return input;
    }

    private static int key(Key key, char character) {
        return Input.toByte(new KeyEvent(key, character, true));
    }

    @Test
    public void testScriptIsTypedWhenProgramWaits() throws Exception {
        Input input = script("ab");

        assertEquals(ReadState.WAITING, input.getReadState());
        assertEquals(ReadState.WAITING, input.getReadState());
        assertEquals(ReadState.READY, input.getReadState());
        assertEquals(ReadState.READY, input.getReadState());
        assertEquals('a', input.read());

        assertEquals(ReadState.WAITING, input.getReadState());
        assertEquals(ReadState.WAITING, input.getReadState());
        assertEquals(ReadState.READY, input.getReadState());
        assertEquals('b', input.read());

        assertEquals(ReadState.ENDED, input.getReadState());
        assertEquals(0, input.read());
    }

    @Test
    public void testPrintingDelaysScript() throws Exception {
        Input input = script("a");

        assertEquals(ReadState.WAITING, input.getReadState());
        assertEquals(ReadState.WAITING, input.getReadState());
        input.printed();
        assertEquals(ReadState.WAITING, input.getReadState());
        assertEquals(ReadState.WAITING, input.getReadState());
        assertEquals(ReadState.READY, input.getReadState());
    }

    @Test
    public void testScriptIsNotReadBeforeTyped() throws Exception {
        Input input = script("a");

        assertEquals(0, input.read());
        assertEquals(ReadState.WAITING, input.getReadState());
    }

    @Test
    public void testKeysAreReadyAtOnceAndGoFirst() throws Exception {
        Input input = script("s");
        input.addKey((byte) 'k');

        assertEquals(ReadState.READY, input.getReadState());
        assertEquals('k', input.read());
        assertEquals(ReadState.WAITING, input.getReadState());
    }

    @Test
    public void testResetReadsFileAgainAndForgetsKeys() throws Exception {
        Input input = script("a");
        input.addKey((byte) 'k');
        input.reset();

        for (int i = 0; i < POLLS; i++) {
            input.getReadState();
        }
        assertEquals('a', input.read());
    }

    @Test
    public void testKeyboardWithoutScriptDoesNotEnd() throws Exception {
        Input input = keyboard();
        assertEquals(ReadState.WAITING, input.getReadState());
        input.addKey((byte) 'x');
        assertEquals(ReadState.READY, input.getReadState());
    }

    @Test
    public void testConsoleIsScript() throws Exception {
        AtomicInteger notified = new AtomicInteger();
        Input input = new Input(null, true, 1, notified::incrementAndGet);
        input.reset();
        input.readConsole(new ByteArrayInputStream("ok".getBytes(StandardCharsets.US_ASCII)));
        input.reset();

        assertEquals(ReadState.READY, input.getReadState());
        assertEquals('o', input.read());
        assertEquals(ReadState.READY, input.getReadState());
        assertEquals('k', input.read());
        assertEquals(ReadState.ENDED, input.getReadState());
        assertEquals(3, notified.get());
    }

    @Test
    public void testKeysAsAdm3aSendsThem() {
        assertEquals(0x0D, key(Key.of(Key.Code.ENTER), '\n'));
        assertEquals(0x08, key(Key.of(Key.Code.BACKSPACE), '\b'));
        assertEquals(0x7F, key(Key.of(Key.Code.DELETE), (char) 0x7F));
        assertEquals(0x1B, key(Key.of(Key.Code.ESCAPE), (char) 0x1B));
        assertEquals(0x08, key(Key.of(Key.Code.LEFT), KeyEvent.NO_CHARACTER));
        assertEquals(0x0A, key(Key.of(Key.Code.DOWN), KeyEvent.NO_CHARACTER));
        assertEquals(0x0B, key(Key.of(Key.Code.UP), KeyEvent.NO_CHARACTER));
        assertEquals(0x0C, key(Key.of(Key.Code.RIGHT), KeyEvent.NO_CHARACTER));
        assertEquals('a', key(Key.of('a'), 'a'));
        assertEquals('A', key(Key.of('a').withShift(), 'A'));
        assertEquals(3, key(Key.ctrl('c'), (char) 3));
        assertEquals(0x1B, key(Key.ctrl('['), (char) 0x1B));
        assertEquals(0, key(Key.ctrl(' '), ' '));
        assertEquals(-1, key(Key.of(Key.Code.F1), KeyEvent.NO_CHARACTER));
        assertEquals(-1, key(Key.of(Key.Code.OTHER), 'é'));
        assertEquals(-1, Input.toByte(new KeyEvent(Key.of('a'), 'a', false)));
    }
}
