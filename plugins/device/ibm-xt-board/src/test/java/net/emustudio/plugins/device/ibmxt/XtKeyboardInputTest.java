/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.junit.Before;
import org.junit.Test;

import java.awt.Component;
import java.awt.event.KeyEvent;
import java.util.Set;

import static java.awt.event.KeyEvent.*;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class XtKeyboardInputTest {
    private final PicContext pic = mock(PicContext.class);
    private final XtKeyboard keyboard = new XtKeyboard(pic, 10);
    private final XtKeyboardInput input = new XtKeyboardInput();
    private final Component source = new Component() { };

    @Before
    public void connectKeyboard() {
        input.attach(keyboard);
    }

    @Test
    public void consumesMappedPressesAndReleasesAndEmitsMakeAndBreakCodes() {
        expectInterrupts(2);
        KeyEvent press = keyEvent(KEY_PRESSED, VK_A);
        KeyEvent release = keyEvent(KEY_RELEASED, VK_A);

        input.keyPressed(press);
        input.keyReleased(release);

        assertTrue(press.isConsumed());
        assertTrue(release.isConsumed());
        assertEquals(0x1e, nextScanCode());
        assertEquals(0x9e, nextScanCode());
        assertEquals(0, nextScanCode());
        verify(pic);
    }

    @Test
    public void emitsRepeatedMakeCodesButOnlyOneBreakForARepeatedKey() {
        expectInterrupts(3);
        KeyEvent repeated = keyEvent(KEY_PRESSED, VK_A);
        KeyEvent extraRelease = keyEvent(KEY_RELEASED, VK_A);

        input.keyPressed(keyEvent(KEY_PRESSED, VK_A));
        input.keyPressed(repeated);
        input.keyReleased(keyEvent(KEY_RELEASED, VK_A));
        input.keyReleased(extraRelease);

        assertTrue(repeated.isConsumed());
        assertFalse(extraRelease.isConsumed());
        assertEquals(0x1e, nextScanCode());
        assertEquals(0x1e, nextScanCode());
        assertEquals(0x9e, nextScanCode());
        assertEquals(0, nextScanCode());
        verify(pic);
    }

    @Test
    public void leavesUnmappedEventsAndUnmatchedReleasesForTheHost() {
        replay(pic);
        KeyEvent unmappedPress = keyEvent(KEY_PRESSED, VK_F12);
        KeyEvent unmappedRelease = keyEvent(KEY_RELEASED, VK_F12);
        KeyEvent unmatchedRelease = keyEvent(KEY_RELEASED, VK_A);

        input.keyPressed(unmappedPress);
        input.keyReleased(unmappedRelease);
        input.keyReleased(unmatchedRelease);

        assertFalse(unmappedPress.isConsumed());
        assertFalse(unmappedRelease.isConsumed());
        assertFalse(unmatchedRelease.isConsumed());
        assertEquals(0, nextScanCode());
        verify(pic);
    }

    @Test
    public void releasingAllKeysClearsBothSourcesAndEmitsEachBreakOnce() {
        expectInterrupts(6);
        input.keyPressed(keyEvent(KEY_PRESSED, VK_A));
        input.setOverlayKey(0x1e, true);
        input.setOverlayKey(0x30, true);
        input.keyPressed(keyEvent(KEY_PRESSED, VK_C));
        input.keyReleased(keyEvent(KEY_RELEASED, VK_C));

        assertEquals(0x1e, nextScanCode());
        assertEquals(0x30, nextScanCode());
        assertEquals(0x2e, nextScanCode());
        assertEquals(0xae, nextScanCode());

        input.releaseKeys();
        input.releaseKeys();
        KeyEvent physicalRelease = keyEvent(KEY_RELEASED, VK_A);
        input.keyReleased(physicalRelease);

        assertEquals(Set.of(0x9e, 0xb0), Set.of(nextScanCode(), nextScanCode()));
        assertEquals(0, nextScanCode());
        assertFalse(physicalRelease.isConsumed());
        verify(pic);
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
        expectInterrupts(keys.length * 2);

        for (int i = 0; i < keys.length; i++) {
            int location = i == 1 ? KEY_LOCATION_RIGHT : i >= 24 ? KEY_LOCATION_NUMPAD : KEY_LOCATION_STANDARD;
            input.keyPressed(keyEvent(KEY_PRESSED, keys[i], location));
            assertEquals(getKeyText(keys[i]), scans[i], nextScanCode());
            input.keyReleased(keyEvent(KEY_RELEASED, keys[i], location));
            assertEquals(getKeyText(keys[i]), scans[i] | 0x80, nextScanCode());
        }
        assertEquals(0, nextScanCode());
        verify(pic);
    }

    @Test
    public void releasesAnXtKeyOnlyAfterAllSourcesLetGo() {
        expectInterrupts(4);
        input.setOverlayKey(0x2a, true);
        input.keyPressed(keyEvent(KEY_PRESSED, VK_SHIFT));
        assertEquals(0x2a, nextScanCode());
        input.setOverlayKey(0x2a, false);
        assertEquals(0, nextScanCode());
        input.keyReleased(keyEvent(KEY_RELEASED, VK_SHIFT));
        assertEquals(0xaa, nextScanCode());

        input.keyPressed(keyEvent(KEY_PRESSED, VK_UP, KEY_LOCATION_STANDARD));
        input.keyPressed(keyEvent(KEY_PRESSED, VK_KP_UP, KEY_LOCATION_NUMPAD));
        input.setOverlayKey(0x48, true);
        assertEquals(0x48, nextScanCode());
        input.keyReleased(keyEvent(KEY_RELEASED, VK_UP, KEY_LOCATION_STANDARD));
        // The numeric keypad key can change its host code before release.
        input.keyReleased(keyEvent(KEY_RELEASED, VK_NUMPAD8, KEY_LOCATION_NUMPAD));
        assertEquals(0, nextScanCode());
        input.setOverlayKey(0x48, false);
        assertEquals(0xc8, nextScanCode());
        assertEquals(0, nextScanCode());
        verify(pic);
    }

    private void expectInterrupts(int count) {
        pic.raise(1);
        expectLastCall().times(count);
        replay(pic);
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
