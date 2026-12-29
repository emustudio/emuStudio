/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static net.emustudio.plugins.device.zxspectrum.ula.Keyboard.CAPS_SHIFT;
import static net.emustudio.plugins.device.zxspectrum.ula.Keyboard.SYMBOL_SHIFT;
import static net.emustudio.plugins.device.zxspectrum.ula.Keyboard.key;
import static org.junit.Assert.*;

public class KeyboardTest {
    // High bytes of the port address which select half-rows (a zero bit selects)
    private static final int CAPS_TO_V = 0xFE;
    private static final int A_TO_G = 0xFD;
    private static final int Q_TO_T = 0xFB;
    private static final int ONE_TO_FIVE = 0xF7;
    private static final int ZERO_TO_SIX = 0xEF;
    private static final int SPACE_TO_B = 0x7F;
    private static final int ALL = 0x00;

    private final Keyboard keyboard = new Keyboard();

    private boolean press(Key.Code code, char character) {
        return keyboard.keyChanged(new KeyEvent(Key.of(code), character, true));
    }

    private boolean press(Key.Code code) {
        return press(code, KeyEvent.NO_CHARACTER);
    }

    private boolean release(Key.Code code) {
        return keyboard.keyChanged(new KeyEvent(Key.of(code), KeyEvent.NO_CHARACTER, false));
    }

    private static int keys(int bits) {
        return 0xE0 | (~bits & 0x1F);
    }

    @Test
    public void testNoKeyIsPressed() {
        assertEquals(0xFF, keyboard.read(ALL));
        assertEquals(0xFF, keyboard.read(0xFF));
    }

    @Test
    public void testSeveralKeysAreHeldInOneHalfRow() {
        assertTrue(press(Key.Code.A, 'a'));
        assertTrue(press(Key.Code.S, 's'));
        assertTrue(press(Key.Code.G, 'g'));

        assertEquals(keys(0b10011), keyboard.read(A_TO_G));
        assertEquals(0xFF, keyboard.read(Q_TO_T));
    }

    @Test
    public void testSelectedHalfRowsAreCombined() {
        press(Key.Code.Q, 'q');
        press(Key.Code.S, 's');
        press(Key.Code.D, 'd');

        assertEquals(keys(0b00111), keyboard.read(A_TO_G & Q_TO_T));
        assertEquals(keys(0b00110), keyboard.read(A_TO_G));
        assertEquals(keys(0b00001), keyboard.read(Q_TO_T));
        assertEquals(keys(0b00111), keyboard.read(ALL));
        assertEquals(0xFF, keyboard.read(ONE_TO_FIVE));
    }

    @Test
    public void testReleaseFreesOnlyItsKey() {
        press(Key.Code.A, 'a');
        press(Key.Code.S, 's');
        press(Key.Code.A, 'a');

        assertTrue(release(Key.Code.A));

        assertEquals(keys(0b00010), keyboard.read(A_TO_G));
        assertFalse(release(Key.Code.A));
    }

    @Test
    public void testModifiersAreShiftKeys() {
        press(Key.Code.SHIFT);
        assertEquals(keys(0b00001), keyboard.read(CAPS_TO_V));

        press(Key.Code.CTRL);
        assertTrue(keyboard.isPressed(SYMBOL_SHIFT));
        release(Key.Code.CTRL);
        assertFalse(keyboard.isPressed(SYMBOL_SHIFT));

        press(Key.Code.ALT);
        assertEquals(keys(0b00010), keyboard.read(SPACE_TO_B));
    }

    @Test
    public void testDigitsEnterAndSpace() {
        press(Key.Code.DIGIT_1, '1');
        press(Key.Code.DIGIT_6, '6');
        press(Key.Code.DIGIT_0, '0');
        press(Key.Code.ENTER);
        press(Key.Code.SPACE, ' ');

        assertEquals(keys(0b00001), keyboard.read(ONE_TO_FIVE));
        assertEquals(keys(0b10001), keyboard.read(ZERO_TO_SIX));
        assertTrue(keyboard.isPressed(key('\n')));
        assertTrue(keyboard.isPressed(key(' ')));
    }

    @Test
    public void testBackspaceAndArrowsAreCapsShiftWithDigits() {
        press(Key.Code.BACKSPACE);
        assertTrue(keyboard.isPressed(CAPS_SHIFT));
        assertTrue(keyboard.isPressed(key('0')));
        release(Key.Code.BACKSPACE);

        press(Key.Code.LEFT);
        press(Key.Code.RIGHT);
        assertEquals(keys(0b10000), keyboard.read(ONE_TO_FIVE));
        assertEquals(keys(0b00100), keyboard.read(ZERO_TO_SIX));
        assertTrue(keyboard.isPressed(CAPS_SHIFT));

        release(Key.Code.LEFT);
        assertTrue(keyboard.isPressed(CAPS_SHIFT));
        release(Key.Code.RIGHT);
        assertFalse(keyboard.isPressed(CAPS_SHIFT));
    }

    @Test
    public void testSymbolIsTypedWithSymbolShiftInsteadOfCapsShift() {
        press(Key.Code.SHIFT);
        assertTrue(keyboard.keyChanged(new KeyEvent(Key.of(Key.Code.SEMICOLON).withShift(), ':', true)));

        assertTrue(keyboard.isPressed(SYMBOL_SHIFT));
        assertTrue(keyboard.isPressed(key('Z')));
        assertFalse(keyboard.isPressed(CAPS_SHIFT));

        release(Key.Code.SEMICOLON);
        assertTrue(keyboard.isPressed(CAPS_SHIFT));
        assertFalse(keyboard.isPressed(SYMBOL_SHIFT));
    }

    @Test
    public void testNumpadTypesByCharacter() {
        assertTrue(press(Key.Code.NUMPAD_5, '5'));
        assertTrue(press(Key.Code.NUMPAD_ADD, '+'));

        assertTrue(keyboard.isPressed(key('5')));
        assertTrue(keyboard.isPressed(key('K')));
        assertTrue(keyboard.isPressed(SYMBOL_SHIFT));
    }

    @Test
    public void testOtherKeysAreNotUsed() {
        assertFalse(press(Key.Code.F1));
        assertFalse(press(Key.Code.OTHER, '\u00e4'));
        assertFalse(release(Key.Code.F1));
        assertEquals(0xFF, keyboard.read(ALL));
    }

    @Test
    public void testEscapeDoesNothingButCannotCloseWindow() {
        assertTrue(press(Key.Code.ESCAPE));
        assertEquals(0xFF, keyboard.read(ALL));
        assertTrue(release(Key.Code.ESCAPE));
    }

    @Test
    public void testShortClickLastsFewFrames() {
        clickShortly(key('A'));
        passFrames(Keyboard.CLICK_FRAMES - 1);
        keyboard.focusLost();
        assertEquals(keys(0b00001), keyboard.read(ALL));

        passFrames(1);
        assertEquals(0xFF, keyboard.read(ALL));
    }

    @Test
    public void testClickedKeyIsPressedAsLongAsTheMouseButton() {
        keyboard.click(key('A'), true);
        passFrames(100);
        assertEquals(keys(0b00001), keyboard.read(ALL));

        keyboard.click(key('A'), false);
        assertEquals(0xFF, keyboard.read(ALL));
    }

    @Test
    public void testClickedShiftStaysUntilNextKeyIsReleased() {
        AtomicInteger released = new AtomicInteger();
        keyboard.setShiftsReleasedListener(released::incrementAndGet);
        for (int shift : new int[]{CAPS_SHIFT, SYMBOL_SHIFT}) {
            released.set(0);
            keyboard.click(shift, true);
            passFrames(100);
            assertTrue(keyboard.isPressed(shift));
            clickShortly(key('A'));
            assertTrue(keyboard.isPressed(shift));
            assertEquals(0, released.get());
            passFrames(Keyboard.CLICK_FRAMES);
            assertEquals(0xFF, keyboard.read(ALL));
            assertEquals(1, released.get());

            keyboard.click(shift, true);
            press(Key.Code.SHIFT);
            release(Key.Code.SHIFT);
            press(Key.Code.A, 'a');
            assertTrue(keyboard.isPressed(shift));
            release(Key.Code.A);
            assertEquals(0xFF, keyboard.read(ALL));
            assertEquals(2, released.get());

            keyboard.click(shift, true);
            keyboard.click(shift, false);
            assertEquals(0xFF, keyboard.read(ALL));
            assertEquals("The user released it", 2, released.get());
        }
    }

    @Test
    public void testBothClickedShiftsAreReleasedAfterFewFrames() {
        AtomicInteger released = new AtomicInteger();
        keyboard.setShiftsReleasedListener(released::incrementAndGet);
        keyboard.click(CAPS_SHIFT, true);
        keyboard.click(SYMBOL_SHIFT, true);
        assertTrue(keyboard.isPressed(CAPS_SHIFT));
        assertTrue(keyboard.isPressed(SYMBOL_SHIFT));

        passFrames(Keyboard.CLICK_FRAMES);
        assertEquals(0xFF, keyboard.read(ALL));
        assertEquals(1, released.get());
    }

    @Test
    public void testListenerGetsKeysHeldOnTheHost() {
        List<Set<Integer>> changes = new ArrayList<>();
        keyboard.setHostKeysListener(changes::add);
        press(Key.Code.SHIFT);
        press(Key.Code.SHIFT); // repeated
        press(Key.Code.QUOTE, '"');
        clickShortly(key('A'));
        release(Key.Code.QUOTE);
        press(Key.Code.LEFT);
        keyboard.focusLost();
        keyboard.focusLost();

        assertEquals(List.of(Set.of(CAPS_SHIFT), Set.of(SYMBOL_SHIFT, key('P')), Set.of(CAPS_SHIFT),
                Set.of(CAPS_SHIFT, key('5')), Set.of()), changes);
    }

    private void clickShortly(int key) {
        keyboard.click(key, true);
        keyboard.click(key, false);
    }

    private void passFrames(int count) {
        for (int i = 0; i < count; i++) {
            keyboard.nextFrame();
        }
    }

    @Test
    public void testLostFocusReleasesAllKeys() {
        press(Key.Code.SHIFT);
        press(Key.Code.Z, 'z');
        press(Key.Code.SEMICOLON, ';');

        keyboard.focusLost();

        assertEquals(0xFF, keyboard.read(ALL));
        assertFalse(release(Key.Code.Z));
    }
}
