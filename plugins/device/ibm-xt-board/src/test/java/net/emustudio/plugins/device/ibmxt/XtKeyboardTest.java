/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static java.awt.event.KeyEvent.*;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class XtKeyboardTest {
    private static final int CLOCK = 0x40;
    private static final int CLEAR = 0x80;
    // At 10 kHz, six milliseconds is 60 cycles and two milliseconds is 20 cycles.
    private static final int RESET_CYCLES = 60;
    private static final int SELF_TEST_CYCLES = 20;
    private static final int SCRIPT_INTERVAL = 200;

    @Rule
    public final TemporaryFolder files = new TemporaryFolder();

    private final PicContext pic = mock(PicContext.class);
    private final List<Integer> interrupts = new ArrayList<>();
    private final XtKeyboard keyboard = new XtKeyboard();
    private final Component source = new Component() {
    };

    private static void assertCodes(Path script, int... expected) throws IOException {
        byte[] codes = new byte[expected.length];
        for (int i = 0; i < expected.length; i++) codes[i] = (byte) expected[i];
        assertArrayEquals(codes, XtKeyboard.readScript(script));
    }

    @Before
    public void connectKeyboard() {
        pic.raise(anyInt());
        expectLastCall().andStubAnswer(() -> {
            interrupts.add(getCurrentArgument(0));
            return null;
        });
        replay(pic);
        keyboard.connect(pic, 10);
    }

    @Test
    public void holdsTheLatchUntilClearedAndDeliversQueuedBytesInOrder() {
        keyboard.enqueue(0);
        keyboard.enqueue(0x1e);
        keyboard.enqueue(0x9e);
        keyboard.advance(1);
        assertEquals(0, keyboard.read());
        assertEquals(List.of(), interrupts);

        keyboard.control(CLOCK);
        keyboard.advance(1);
        assertEquals(0x1e, keyboard.read());
        keyboard.advance(1);
        assertEquals(0x1e, keyboard.read());
        assertEquals(List.of(1), interrupts);

        keyboard.control(CLOCK | CLEAR);
        keyboard.advance(1);
        assertEquals(0, keyboard.read());
        assertEquals(List.of(1), interrupts);

        keyboard.control(CLOCK);
        keyboard.advance(1);
        assertEquals(0x9e, keyboard.read());
        assertEquals(List.of(1, 1), interrupts);
    }

    @Test
    public void preservesTheOldestSixtyFourQueuedBytesWhenTheBufferIsFull() {
        for (int code = 1; code <= 65; code++) {
            keyboard.enqueue(code);
        }
        keyboard.control(CLOCK);

        for (int code = 1; code <= 64; code++) {
            keyboard.advance(1);
            assertEquals("Queued scan code " + code, code, keyboard.read());
            clearLatch();
        }
        keyboard.advance(1);

        assertEquals(0, keyboard.read());
        assertEquals(64, interrupts.size());
    }

    @Test
    public void aClockPulseShorterThanSixMillisecondsDoesNotTriggerSelfTest() {
        keyboard.advance(RESET_CYCLES - 1);
        keyboard.control(CLOCK);
        keyboard.advance(SELF_TEST_CYCLES);

        assertEquals(0, keyboard.read());
        assertEquals(List.of(), interrupts);
    }

    @Test
    public void selfTestCompletesAtTwoMillisecondsAndTakesPriorityOverQueuedKeys() {
        keyboard.advance(RESET_CYCLES);
        keyboard.control(CLOCK);
        keyboard.advance(SELF_TEST_CYCLES - 1);
        assertEquals(0, keyboard.read());
        assertEquals(List.of(), interrupts);

        keyboard.enqueue(0x1e);
        keyboard.advance(1);
        assertEquals(0xaa, keyboard.read());
        assertEquals(List.of(1), interrupts);

        clearLatch();
        keyboard.advance(1);
        assertEquals(0x1e, keyboard.read());
        assertEquals(List.of(1, 1), interrupts);
    }

    @Test
    public void longClockInhibitClearsAnUnreadKeyWhenClockReturnsHigh() {
        keyboard.control(CLOCK);
        keyboard.enqueue(0x1e);
        keyboard.advance(1);
        keyboard.control(0);
        keyboard.advance(RESET_CYCLES + 1);
        assertEquals(0x1e, keyboard.read());

        keyboard.control(CLOCK);
        assertEquals(0, keyboard.read());
        keyboard.advance(SELF_TEST_CYCLES);

        assertEquals(0xaa, keyboard.read());
        assertEquals(List.of(1, 1), interrupts);
    }

    @Test
    public void scriptWaitsForItsStartDelayAndGivesQueuedLiveInputPriority() {
        keyboard.setScript(new byte[]{(byte) 0x9e}, 30);
        keyboard.control(CLOCK);
        keyboard.advance(29);
        assertEquals(0, keyboard.read());
        assertEquals(List.of(), interrupts);

        keyboard.enqueue(0x30);
        keyboard.advance(1);
        assertEquals(0x30, keyboard.read());
        clearLatch();
        keyboard.advance(1);

        assertEquals(0x9e, keyboard.read());
        assertEquals(List.of(1, 1), interrupts);
    }

    @Test
    public void scriptPacesBytesAndStopsAtTheEnd() {
        keyboard.setScript(new byte[]{0x1e, (byte) 0x9e}, 0);
        keyboard.control(CLOCK);
        keyboard.advance(1);
        assertEquals(0x1e, keyboard.read());
        clearLatch();

        keyboard.advance(SCRIPT_INTERVAL - 1);
        assertEquals(0, keyboard.read());
        assertEquals(List.of(1), interrupts);
        keyboard.advance(1);
        assertEquals(0x9e, keyboard.read());
        clearLatch();

        keyboard.advance(SCRIPT_INTERVAL);
        assertEquals(0, keyboard.read());
        assertEquals(List.of(1, 1), interrupts);
    }

    @Test
    public void resetDropsPendingKeysAndRestartsScriptAndDelay() {
        keyboard.setScript(new byte[]{0x1e, (byte) 0x9e}, 30);
        keyboard.control(CLOCK);
        keyboard.advance(30);
        assertEquals(0x1e, keyboard.read());
        keyboard.enqueue(0x30);

        keyboard.reset();
        assertEquals(0, keyboard.read());
        keyboard.advance(1);
        assertEquals(List.of(1), interrupts);
        keyboard.control(CLOCK);
        keyboard.advance(28);
        assertEquals(0, keyboard.read());
        keyboard.advance(1);

        assertEquals(0x1e, keyboard.read());
        assertEquals(List.of(1, 1), interrupts);
    }

    @Test
    public void mapsXtRowsFunctionKeysAndKeypad() {
        assertScanCodes(new int[]{VK_1, VK_0, VK_MINUS, VK_EQUALS}, 0x02, 0x0b, 0x0c, 0x0d);
        assertScanCodes(new int[]{VK_Q, VK_P, VK_OPEN_BRACKET, VK_CLOSE_BRACKET}, 0x10, 0x19, 0x1a, 0x1b);
        assertScanCodes(new int[]{VK_A, VK_L, VK_SEMICOLON, VK_QUOTE}, 0x1e, 0x26, 0x27, 0x28);
        assertScanCodes(new int[]{VK_Z, VK_M, VK_COMMA, VK_PERIOD, VK_SLASH}, 0x2c, 0x32, 0x33, 0x34, 0x35);
        assertScanCodes(new int[]{VK_F1, VK_F5, VK_F10}, 0x3b, 0x3f, 0x44);
        assertScanCodes(new int[]{VK_NUMPAD0, VK_NUMPAD1, VK_NUMPAD2, VK_NUMPAD3, VK_NUMPAD4,
                        VK_NUMPAD5, VK_NUMPAD6, VK_NUMPAD7, VK_NUMPAD8, VK_NUMPAD9},
                0x52, 0x4f, 0x50, 0x51, 0x4b, 0x4c, 0x4d, 0x47, 0x48, 0x49);
        assertScanCodes(new int[]{VK_ESCAPE, VK_BACK_SPACE, VK_TAB, VK_ENTER, VK_BACK_QUOTE, VK_BACK_SLASH,
                        VK_SPACE, VK_CAPS_LOCK, VK_NUM_LOCK, VK_SCROLL_LOCK}, 1, 0x0e, 0x0f, 0x1c, 0x29, 0x2b,
                0x39, 0x3a, 0x45, 0x46);
        assertScanCodes(new int[]{VK_HOME, VK_UP, VK_PAGE_UP, VK_LEFT, VK_RIGHT, VK_END, VK_DOWN, VK_PAGE_DOWN,
                        VK_INSERT, VK_DELETE, VK_DECIMAL, VK_SUBTRACT, VK_ADD}, 0x47, 0x48, 0x49, 0x4b, 0x4d, 0x4f,
                0x50, 0x51, 0x52, 0x53, 0x53, 0x4a, 0x4e);
    }

    @Test
    public void handlesShiftLocationsOtherModifierKeysAndUnmappedKeys() {
        assertEquals(0x2a, XtKeyboard.scanCode(keyEvent(KEY_PRESSED, VK_SHIFT, KEY_LOCATION_LEFT)));
        assertEquals(0x36, XtKeyboard.scanCode(keyEvent(KEY_PRESSED, VK_SHIFT, KEY_LOCATION_RIGHT)));
        assertScanCodes(new int[]{VK_CONTROL, VK_ALT, VK_ALT_GRAPH, VK_MULTIPLY, VK_PRINTSCREEN},
                0x1d, 0x38, 0x38, 0x37, 0x37);
        assertScanCodes(new int[]{VK_UNDEFINED, VK_F11, VK_F12, VK_WINDOWS, -1}, 0, 0, 0, 0, 0);
    }

    @Test
    public void consumesMappedPressesAndReleasesAndEmitsMakeAndBreakCodes() {
        KeyEvent press = keyEvent(KEY_PRESSED, VK_A);
        KeyEvent release = keyEvent(KEY_RELEASED, VK_A);

        keyboard.keyPressed(press);
        keyboard.keyReleased(release);

        assertTrue(press.isConsumed());
        assertTrue(release.isConsumed());
        assertEquals(0x1e, nextScanCode());
        assertEquals(0x9e, nextScanCode());
        assertEquals(0, nextScanCode());
        assertEquals(2, interrupts.size());
    }

    @Test
    public void emitsRepeatedMakeCodesButOnlyOneBreakForARepeatedKey() {
        KeyEvent repeated = keyEvent(KEY_PRESSED, VK_A);
        KeyEvent extraRelease = keyEvent(KEY_RELEASED, VK_A);

        keyboard.keyPressed(keyEvent(KEY_PRESSED, VK_A));
        keyboard.keyPressed(repeated);
        keyboard.keyReleased(keyEvent(KEY_RELEASED, VK_A));
        keyboard.keyReleased(extraRelease);

        assertTrue(repeated.isConsumed());
        assertFalse(extraRelease.isConsumed());
        assertEquals(0x1e, nextScanCode());
        assertEquals(0x1e, nextScanCode());
        assertEquals(0x9e, nextScanCode());
        assertEquals(0, nextScanCode());
        assertEquals(3, interrupts.size());
    }

    @Test
    public void leavesUnmappedEventsAndUnmatchedReleasesForTheHost() {
        KeyEvent unmappedPress = keyEvent(KEY_PRESSED, VK_F12);
        KeyEvent unmappedRelease = keyEvent(KEY_RELEASED, VK_F12);
        KeyEvent unmatchedRelease = keyEvent(KEY_RELEASED, VK_A);

        keyboard.keyPressed(unmappedPress);
        keyboard.keyReleased(unmappedRelease);
        keyboard.keyReleased(unmatchedRelease);

        assertFalse(unmappedPress.isConsumed());
        assertFalse(unmappedRelease.isConsumed());
        assertFalse(unmatchedRelease.isConsumed());
        assertEquals(0, nextScanCode());
        assertEquals(0, interrupts.size());
    }

    @Test
    public void releasingAllKeysClearsBothSourcesAndEmitsEachBreakOnce() {
        keyboard.keyPressed(keyEvent(KEY_PRESSED, VK_A));
        keyboard.setOverlayKey(0x1e, true);
        keyboard.setOverlayKey(0x30, true);
        keyboard.keyPressed(keyEvent(KEY_PRESSED, VK_C));
        keyboard.keyReleased(keyEvent(KEY_RELEASED, VK_C));

        assertEquals(0x1e, nextScanCode());
        assertEquals(0x30, nextScanCode());
        assertEquals(0x2e, nextScanCode());
        assertEquals(0xae, nextScanCode());

        keyboard.releaseKeys();
        keyboard.releaseKeys();
        KeyEvent physicalRelease = keyEvent(KEY_RELEASED, VK_A);
        keyboard.keyReleased(physicalRelease);

        assertEquals(Set.of(0x9e, 0xb0), Set.of(nextScanCode(), nextScanCode()));
        assertEquals(0, nextScanCode());
        assertFalse(physicalRelease.isConsumed());
        assertEquals(6, interrupts.size());
    }

    @Test
    public void sendsXtMakesAndBreaksForModifiersFunctionKeysAndNavigation() {
        int[] keys = {VK_SHIFT, VK_SHIFT, VK_CONTROL, VK_ALT, VK_F1, VK_F2, VK_F3, VK_F4, VK_F5,
                VK_F6, VK_F7, VK_F8, VK_F9, VK_F10, VK_HOME, VK_END, VK_PAGE_UP, VK_PAGE_DOWN,
                VK_INSERT, VK_DELETE, VK_UP, VK_LEFT, VK_RIGHT, VK_DOWN,
                VK_KP_UP, VK_KP_LEFT, VK_KP_RIGHT, VK_KP_DOWN, VK_CLEAR};
        int[] scans = {0x2a, 0x36, 0x1d, 0x38, 0x3b, 0x3c, 0x3d, 0x3e, 0x3f,
                0x40, 0x41, 0x42, 0x43, 0x44, 0x47, 0x4f, 0x49, 0x51,
                0x52, 0x53, 0x48, 0x4b, 0x4d, 0x50, 0x48, 0x4b, 0x4d, 0x50, 0x4c};

        for (int i = 0; i < keys.length; i++) {
            int location = i == 1 ? KEY_LOCATION_RIGHT : i >= 24 ? KEY_LOCATION_NUMPAD : KEY_LOCATION_STANDARD;
            keyboard.keyPressed(keyEvent(KEY_PRESSED, keys[i], location));
            assertEquals(getKeyText(keys[i]), scans[i], nextScanCode());
            keyboard.keyReleased(keyEvent(KEY_RELEASED, keys[i], location));
            assertEquals(getKeyText(keys[i]), scans[i] | 0x80, nextScanCode());
        }
        assertEquals(0, nextScanCode());
        assertEquals(keys.length * 2, interrupts.size());
    }

    @Test
    public void releasesAnXtKeyOnlyAfterAllSourcesLetGo() {
        keyboard.setOverlayKey(0x2a, true);
        keyboard.keyPressed(keyEvent(KEY_PRESSED, VK_SHIFT));
        assertEquals(0x2a, nextScanCode());
        keyboard.setOverlayKey(0x2a, false);
        assertEquals(0, nextScanCode());
        keyboard.keyReleased(keyEvent(KEY_RELEASED, VK_SHIFT));
        assertEquals(0xaa, nextScanCode());

        keyboard.keyPressed(keyEvent(KEY_PRESSED, VK_UP, KEY_LOCATION_STANDARD));
        keyboard.keyPressed(keyEvent(KEY_PRESSED, VK_KP_UP, KEY_LOCATION_NUMPAD));
        keyboard.setOverlayKey(0x48, true);
        assertEquals(0x48, nextScanCode());
        keyboard.keyReleased(keyEvent(KEY_RELEASED, VK_UP, KEY_LOCATION_STANDARD));
        // The numeric keypad key can change its host code before release.
        keyboard.keyReleased(keyEvent(KEY_RELEASED, VK_NUMPAD8, KEY_LOCATION_NUMPAD));
        assertEquals(0, nextScanCode());
        keyboard.setOverlayKey(0x48, false);
        assertEquals(0xc8, nextScanCode());
        assertEquals(0, nextScanCode());
        assertEquals(4, interrupts.size());
    }

    @Test
    public void ignoresHostAndOverlayInputWhileDisconnected() {
        keyboard.connect(null, 0);
        KeyEvent press = keyEvent(KEY_PRESSED, VK_A);

        keyboard.keyPressed(press);
        keyboard.setOverlayKey(0x30, true);
        keyboard.releaseKeys();
        keyboard.connect(pic, 10);

        assertFalse(press.isConsumed());
        assertEquals(0, nextScanCode());
        assertEquals(0, interrupts.size());
    }

    @Test
    public void translatesTextUsingTheXtKeyboardLayout() throws IOException {
        Path script = Files.writeString(files.newFile().toPath(), "aB: \\x3B\\xBB\\\\");

        assertCodes(script, 0x1e, 0x9e, 0x2a, 0x30, 0xb0, 0xaa, 0x2a, 0x27, 0xa7, 0xaa,
                0x39, 0xb9, 0x3b, 0xbb, 0x2b, 0xab);
    }

    @Test
    public void everyPrintableAsciiCharacterProducesAKeystroke() throws IOException {
        StringBuilder text = new StringBuilder();
        for (char character = ' '; character <= '~'; character++) {
            if (character == '\\') text.append('\\');
            text.append(character);
        }
        Path script = Files.writeString(files.newFile().toPath(), text);

        int keys = 0;
        for (byte code : XtKeyboard.readScript(script)) {
            if (code > 0 && code != 0x2a) keys++;
            assertNotEquals(0, code);
        }
        assertEquals(95, keys);
    }

    @Test
    public void translatesLineEndingsAndControlEscapes() throws IOException {
        Path script = Files.writeString(files.newFile().toPath(), "\r\n\n\r\t\\n\\r\\t\\b\\e");

        assertCodes(script, 0x1c, 0x9c, 0x1c, 0x9c, 0x1c, 0x9c, 0x0f, 0x8f,
                0x1c, 0x9c, 0x1c, 0x9c, 0x0f, 0x8f, 0x0e, 0x8e, 0x01, 0x81);
    }

    @Test
    public void reportsMalformedEscapesAndNonAsciiInput() throws IOException {
        Path script = files.newFile("keys.txt").toPath();
        for (String invalid : new String[]{"a\\", "a\\q", "a\\x1", "a\\x1G"}) {
            Files.writeString(script, invalid);
            IOException error = assertThrows(IOException.class, () -> XtKeyboard.readScript(script));
            assertTrue(error.getMessage().contains("keys.txt at character 2"));
        }
        Files.write(script, new byte[]{(byte) 0x9c});
        IOException error = assertThrows(IOException.class, () -> XtKeyboard.readScript(script));
        assertTrue(error.getMessage().contains("keys.txt must contain ASCII text"));
    }

    private void assertScanCodes(int[] keys, int... scans) {
        assertEquals(keys.length, scans.length);
        for (int i = 0; i < keys.length; i++) {
            assertEquals(getKeyText(keys[i]), scans[i], XtKeyboard.scanCode(keyEvent(KEY_PRESSED, keys[i])));
        }
    }

    private void clearLatch() {
        keyboard.control(CLOCK | CLEAR);
        keyboard.control(CLOCK);
    }

    private KeyEvent keyEvent(int id, int key) {
        return keyEvent(id, key, KEY_LOCATION_STANDARD);
    }

    private KeyEvent keyEvent(int id, int key, int location) {
        return new KeyEvent(source, id, 0, 0, key, CHAR_UNDEFINED, location);
    }

    private int nextScanCode() {
        keyboard.control(0xc0);
        keyboard.control(0x40);
        keyboard.advance(1);
        return keyboard.read();
    }
}
