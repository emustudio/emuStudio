/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.plugin.device.DeviceContext.ReadState;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class InputTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final AtomicInteger changes = new AtomicInteger();

    private Input keyboard() {
        return new Input(null, false, '\n', changes::incrementAndGet);
    }

    private static KeyEvent press(Key key, char character) {
        return new KeyEvent(key, character, true);
    }

    private static int typed(Key key, char character) {
        Input input = new Input(null, false, '\n', () -> {
        });
        assertTrue(input.keyChanged(press(key, character)));
        return input.read() & 0xFF;
    }

    @Test
    public void testFileIsReadWholeAndThenEnds() throws IOException {
        Path file = folder.newFile().toPath();
        Files.writeString(file, "ab");
        Input input = new Input(file, false, '\n', changes::incrementAndGet);

        input.reset();

        assertTrue(changes.get() > 0);
        assertEquals(ReadState.READY, input.getReadState());
        assertEquals('a', input.read());
        assertEquals('b', input.read());
        assertEquals(ReadState.ENDED, input.getReadState());
        assertEquals(0, input.read());
    }

    @Test
    public void testResetReadsFileAgain() throws IOException {
        Path file = folder.newFile().toPath();
        Files.writeString(file, "ab");
        Input input = new Input(file, false, '\n', changes::incrementAndGet);
        input.reset();
        input.read();

        input.reset();

        assertEquals('a', input.read());
        assertEquals('b', input.read());
    }

    @Test
    public void testMissingFileIsEndedInput() {
        Input input = new Input(folder.getRoot().toPath().resolve("missing"), false, '\n', changes::incrementAndGet);
        try {
            input.reset();
        } catch (IOException expected) {
            // reported by the device
        }
        assertEquals(ReadState.ENDED, input.getReadState());
    }

    @Test
    public void testKeyboardWaitsAndDoesNotEnd() {
        Input input = keyboard();
        assertEquals(ReadState.WAITING, input.getReadState());

        assertTrue(input.keyChanged(press(Key.of('x'), 'x')));

        assertEquals(1, changes.get());
        assertEquals(ReadState.READY, input.getReadState());
        assertEquals('x', input.read());
        assertEquals(ReadState.WAITING, input.getReadState());
    }

    @Test
    public void testResetForgetsKeys() throws IOException {
        Input input = keyboard();
        input.keyChanged(press(Key.of('x'), 'x'));

        input.reset();

        assertEquals(ReadState.WAITING, input.getReadState());
    }

    @Test
    public void testInputEndsUntilResetAfterItsLastKey() throws IOException {
        Input input = keyboard();
        input.keyChanged(press(Key.of('x'), 'x'));
        input.end();
        assertEquals(ReadState.READY, input.getReadState());
        assertEquals('x', input.read());
        assertEquals(ReadState.ENDED, input.getReadState());

        input.reset();

        assertEquals(ReadState.WAITING, input.getReadState());
    }

    @Test
    public void testConsoleIsReadUntilItEndsAndResetKeepsIt() throws IOException {
        Input input = new Input(null, true, '\n', changes::incrementAndGet);
        input.readConsole(new ByteArrayInputStream("hi".getBytes(StandardCharsets.US_ASCII)));

        input.reset();

        assertEquals(ReadState.READY, input.getReadState());
        assertEquals('h', input.read());
        assertEquals('i', input.read());
        assertEquals(ReadState.ENDED, input.getReadState());
    }

    @Test
    public void testKeysAreTranslatedToBytes() {
        assertEquals('A', typed(Key.of('a').withShift(), 'A'));
        assertEquals('\n', typed(Key.of(Key.Code.ENTER), KeyEvent.NO_CHARACTER));
        assertEquals('\n', typed(Key.of(Key.Code.NUMPAD_ENTER), KeyEvent.NO_CHARACTER));
        assertEquals('\b', typed(Key.of(Key.Code.BACKSPACE), KeyEvent.NO_CHARACTER));
        assertEquals('\t', typed(Key.of(Key.Code.TAB), KeyEvent.NO_CHARACTER));
        assertEquals(0x1B, typed(Key.of(Key.Code.ESCAPE), KeyEvent.NO_CHARACTER));
        assertEquals(0x7F, typed(Key.of(Key.Code.DELETE), KeyEvent.NO_CHARACTER));
        assertEquals(3, typed(Key.ctrl('c'), 'c'));
        assertEquals(4, typed(Key.ctrl('d'), 'd'));
        assertEquals(0, typed(Key.of(Key.Code.SPACE).withCtrl(), ' '));
        assertEquals(0xE4, typed(Key.of(Key.Code.OTHER), 'ä'));
    }

    @Test
    public void testCodesAreAddedInTheirOrder() {
        Input input = keyboard();

        input.addCodes(" 27  0x5B 255 ");

        assertEquals(1, changes.get());
        assertEquals(27, input.read());
        assertEquals('[', input.read());
        assertEquals((byte) 0xFF, input.read());
        assertEquals(ReadState.WAITING, input.getReadState());
    }

    @Test
    public void testNoCodeIsAddedIfAnyIsInvalid() {
        Input input = keyboard();
        for (String codes : new String[]{"65 256", "65 -1", "65 x"}) {
            assertThrows(codes, IllegalArgumentException.class, () -> input.addCodes(codes));
        }
        input.addCodes("  ");

        assertEquals(ReadState.WAITING, input.getReadState());
        assertEquals(0, changes.get());
    }

    @Test
    public void testOtherKeysAreNotUsed() {
        Input input = keyboard();
        assertFalse(input.keyChanged(new KeyEvent(Key.of('x'), 'x', false)));
        assertFalse(input.keyChanged(press(Key.of(Key.Code.F1), KeyEvent.NO_CHARACTER)));
        assertFalse(input.keyChanged(press(Key.of(Key.Code.OTHER), '€')));
        assertFalse(input.keyChanged(press(Key.ctrl('1'), '1')));
        assertEquals(ReadState.WAITING, input.getReadState());
        assertEquals(0, changes.get());
    }
}
