/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.junit.Before;
import org.junit.Test;

import java.awt.Component;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

import static java.awt.event.KeyEvent.*;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;

public class XtKeyboardTest {
    private static final int CLOCK = 0x40;
    private static final int CLEAR = 0x80;
    // At 10 kHz, six milliseconds is 60 cycles and two milliseconds is 20 cycles.
    private static final int RESET_CYCLES = 60;
    private static final int SELF_TEST_CYCLES = 20;
    private static final int SCRIPT_INTERVAL = 200;

    private final PicContext pic = mock(PicContext.class);
    private final List<Integer> interrupts = new ArrayList<>();
    private final XtKeyboard keyboard = new XtKeyboard(pic, 10);
    private final Component input = new Component() { };

    @Before
    public void recordInterrupts() {
        pic.raise(anyInt());
        expectLastCall().andStubAnswer(() -> {
            interrupts.add(getCurrentArgument(0));
            return null;
        });
        replay(pic);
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
        assertEquals(0x2a, XtKeyboard.scanCode(keyEvent(VK_SHIFT, KEY_LOCATION_LEFT)));
        assertEquals(0x36, XtKeyboard.scanCode(keyEvent(VK_SHIFT, KEY_LOCATION_RIGHT)));
        assertScanCodes(new int[]{VK_CONTROL, VK_ALT, VK_ALT_GRAPH, VK_MULTIPLY, VK_PRINTSCREEN},
                0x1d, 0x38, 0x38, 0x37, 0x37);
        assertScanCodes(new int[]{VK_UNDEFINED, VK_F11, VK_F12, VK_WINDOWS, -1}, 0, 0, 0, 0, 0);
    }

    private void assertScanCodes(int[] keys, int... scans) {
        assertEquals(keys.length, scans.length);
        for (int i = 0; i < keys.length; i++) {
            assertEquals(getKeyText(keys[i]), scans[i], XtKeyboard.scanCode(keyEvent(keys[i], KEY_LOCATION_STANDARD)));
        }
    }

    private KeyEvent keyEvent(int key, int location) {
        return new KeyEvent(input, KEY_PRESSED, 0, 0, key, CHAR_UNDEFINED, location);
    }

    private void clearLatch() {
        keyboard.control(CLOCK | CLEAR);
        keyboard.control(CLOCK);
    }
}
