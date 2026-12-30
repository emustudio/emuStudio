/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static net.emustudio.emulib.ui.Key.Code.*;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class XtKeyboardTest {
    private static final int CLOCK = 0x40;
    private static final int CLEAR = 0x80;
    // At 10 kHz, six milliseconds is 60 cycles and two milliseconds is 20 cycles.
    private static final int RESET_CYCLES = 60;
    private static final int SELF_TEST_CYCLES = 20;
    private static final int KEY_CYCLES = 20;
    private static final int SCRIPT_INTERVAL = 200;

    @Rule
    public final TemporaryFolder files = new TemporaryFolder();

    private final PicContext pic = mock(PicContext.class);
    private final List<Integer> interrupts = new ArrayList<>();
    private final XtKeyboard keyboard = new XtKeyboard();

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
        keyboard.advance(KEY_CYCLES);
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
            keyboard.advance(KEY_CYCLES);
            assertEquals("Queued scan code " + code, code, keyboard.read());
            clearLatch();
        }
        keyboard.advance(KEY_CYCLES);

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
        keyboard.advance(KEY_CYCLES);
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
        keyboard.advance(KEY_CYCLES);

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
    public void mapsKeysOfTheHost() {
        assertScanCodes(List.of(DIGIT_1, DIGIT_0, MINUS, EQUALS), 0x02, 0x0b, 0x0c, 0x0d);
        assertScanCodes(List.of(Q, P, OPEN_BRACKET, CLOSE_BRACKET), 0x10, 0x19, 0x1a, 0x1b);
        assertScanCodes(List.of(A, L, SEMICOLON, QUOTE), 0x1e, 0x26, 0x27, 0x28);
        assertScanCodes(List.of(Z, M, COMMA, PERIOD, SLASH), 0x2c, 0x32, 0x33, 0x34, 0x35);
        assertScanCodes(List.of(F1, F5, F10), 0x3b, 0x3f, 0x44);
        assertScanCodes(List.of(NUMPAD_0, NUMPAD_1, NUMPAD_2, NUMPAD_3, NUMPAD_4, NUMPAD_5, NUMPAD_6, NUMPAD_7, NUMPAD_8,
                NUMPAD_9), 0x52, 0x4f, 0x50, 0x51, 0x4b, 0x4c, 0x4d, 0x47, 0x48, 0x49);
        assertScanCodes(List.of(NUMPAD_DECIMAL, NUMPAD_SUBTRACT, NUMPAD_ADD, NUMPAD_MULTIPLY, NUMPAD_ENTER),
                0x53, 0x4a, 0x4e, 0x37, 0x1c);
        assertScanCodes(List.of(HOME, UP, PAGE_UP, LEFT, RIGHT, END, DOWN, PAGE_DOWN, INSERT, DELETE),
                0x47, 0x48, 0x49, 0x4b, 0x4d, 0x4f, 0x50, 0x51, 0x52, 0x53);
        assertScanCodes(List.of(ESCAPE, BACKSPACE, TAB, ENTER, BACK_QUOTE, BACK_SLASH, SPACE, CAPS_LOCK, NUM_LOCK,
                SCROLL_LOCK), 0x01, 0x0e, 0x0f, 0x1c, 0x29, 0x2b, 0x39, 0x3a, 0x45, 0x46);
        assertScanCodes(List.of(SHIFT, CTRL, ALT, ALT_GRAPH, PRINT_SCREEN), 0x2a, 0x1d, 0x38, 0x38, 0x37);
        assertScanCodes(List.of(F11, F12, META, PAUSE, NUMPAD_DIVIDE, OTHER), 0, 0, 0, 0, 0, 0);
    }

    @Test
    public void emitsRepeatedMakeCodesButOnlyOneBreakForARepeatedKey() {
        assertTrue(press(A));
        assertTrue(press(A));
        assertTrue(release(A));
        assertFalse(release(A));

        assertScanCodes(0x1e, 0x1e, 0x9e);
    }

    @Test
    public void leavesUnmappedKeysAndUnmatchedReleasesForTheHost() {
        assertFalse(press(F12));
        assertFalse(release(F12));
        assertFalse(release(A));

        assertScanCodes();
    }

    @Test
    public void releasingAllKeysClearsBothSourcesAndEmitsEachBreakOnce() {
        press(A);
        keyboard.setOverlayKey(0x1e, true);
        keyboard.setOverlayKey(0x30, true);
        press(C);
        release(C);
        assertScanCodes(0x1e, 0x30, 0x2e, 0xae);

        keyboard.releaseKeys();
        keyboard.releaseKeys();

        assertFalse(release(A));
        assertScanCodes(0x9e, 0xb0);
    }

    @Test
    public void lostFocusReleasesOnlyKeysOfTheHost() {
        press(A);
        press(SHIFT);
        keyboard.setOverlayKey(0x2a, true);
        keyboard.setOverlayKey(0x1d, true);
        assertScanCodes(0x1e, 0x2a, 0x1d);

        keyboard.focusLost();
        assertScanCodes(0x9e);

        keyboard.setOverlayKey(0x2a, false);
        keyboard.setOverlayKey(0x1d, false);
        assertScanCodes(0xaa, 0x9d);
    }

    @Test
    public void releasesAnXtKeyOnlyAfterHostAndOverlayLetGo() {
        keyboard.setOverlayKey(0x2a, true);
        press(SHIFT);
        assertScanCodes(0x2a);
        keyboard.setOverlayKey(0x2a, false);
        assertScanCodes();
        release(SHIFT);
        assertScanCodes(0xaa);
    }

    @Test
    public void releasesAKeypadKeyWhoseHostCodeChangedWithNumLock() {
        press(UP);
        release(NUMPAD_8);

        assertScanCodes(0x48, 0xc8);
    }

    @Test
    public void shiftKeysHaveTheirOwnCodes() {
        press(SHIFT);
        pressRight(SHIFT);
        assertScanCodes(0x2a, 0x36);
        release(SHIFT);
        assertScanCodes(0xaa);
        releaseRight(SHIFT);
        assertScanCodes(0xb6);
    }

    @Test
    public void releasesAnXtKeyAfterTheLastOfTwoHostKeys() {
        press(CTRL);
        pressRight(CTRL);
        press(ENTER);
        press(NUMPAD_ENTER);
        press(ALT);
        press(ALT_GRAPH);
        assertScanCodes(0x1d, 0x1c, 0x38);
        release(CTRL);
        release(NUMPAD_ENTER);
        release(ALT);
        assertScanCodes();
        releaseRight(CTRL);
        release(ENTER);
        release(ALT_GRAPH);
        assertScanCodes(0x9d, 0x9c, 0xb8);
    }

    @Test
    public void lostFocusReleasesTwoHostKeysOnce() {
        press(CTRL);
        pressRight(CTRL);
        assertScanCodes(0x1d);

        keyboard.focusLost();

        assertScanCodes(0x9d);
    }

    @Test
    public void ignoresHostAndOverlayInputWhileDisconnected() {
        keyboard.connect(null, 0);

        assertFalse(press(A));
        keyboard.setOverlayKey(0x30, true);
        keyboard.focusLost();
        keyboard.releaseKeys();
        keyboard.connect(pic, 10);

        assertScanCodes();
    }

    @Test
    public void hostKeysAreMakeCodesOfHeldKeys() {
        pressRight(SHIFT);
        press(ENTER);
        press(NUMPAD_ENTER);
        keyboard.setOverlayKey(0x1e, true);
        assertEquals(Set.of(0x36, 0x1c), keyboard.getHostKeys());

        release(ENTER);
        assertEquals("The other Enter is still held", Set.of(0x36, 0x1c), keyboard.getHostKeys());
        release(NUMPAD_ENTER);
        assertEquals(Set.of(0x36), keyboard.getHostKeys());

        keyboard.focusLost();
        assertEquals(Set.of(), keyboard.getHostKeys());
    }

    @Test
    public void nextScanCodeComesOnlyAfterTheTimeOfItsTransfer() {
        press(SHIFT);
        press(SEMICOLON);
        keyboard.control(CLOCK);
        keyboard.advance(1);
        assertEquals(0x2a, keyboard.read());

        keyboard.advance(1000); // the program may acknowledge the code late
        clearLatch();
        keyboard.advance(KEY_CYCLES - 1);
        assertEquals("BIOS still handles Shift", 0, keyboard.read());

        keyboard.advance(1);
        assertEquals(0x27, keyboard.read());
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
        assertTrue(error.getMessage().contains("keys.txt - only ASCII text is allowed"));
    }

    private boolean press(Key.Code key) {
        return keyboard.keyChanged(new KeyEvent(Key.of(key), KeyEvent.NO_CHARACTER, true));
    }

    private boolean release(Key.Code key) {
        return keyboard.keyChanged(new KeyEvent(Key.of(key), KeyEvent.NO_CHARACTER, false));
    }

    private void pressRight(Key.Code key) {
        keyboard.keyChanged(new KeyEvent(Key.of(key), KeyEvent.NO_CHARACTER, true, true));
    }

    private void releaseRight(Key.Code key) {
        keyboard.keyChanged(new KeyEvent(Key.of(key), KeyEvent.NO_CHARACTER, false, true));
    }

    private static void assertScanCodes(List<Key.Code> keys, int... scans) {
        assertEquals(keys.size(), scans.length);
        for (int i = 0; i < scans.length; i++) {
            assertEquals(keys.get(i).toString(), scans[i], XtKeyboard.scanCode(keys.get(i)));
        }
    }

    // Takes all waiting codes
    private void assertScanCodes(int... scans) {
        List<Integer> expected = Arrays.stream(scans).boxed().collect(Collectors.toList());
        List<Integer> actual = new ArrayList<>();
        for (int code = nextScanCode(); code != 0; code = nextScanCode()) {
            actual.add(code);
        }
        assertEquals(expected, actual);
    }

    private void clearLatch() {
        keyboard.control(CLOCK | CLEAR);
        keyboard.control(CLOCK);
    }

    private int nextScanCode() {
        keyboard.control(0xc0);
        keyboard.control(0x40);
        keyboard.advance(KEY_CYCLES);
        return keyboard.read();
    }
}
