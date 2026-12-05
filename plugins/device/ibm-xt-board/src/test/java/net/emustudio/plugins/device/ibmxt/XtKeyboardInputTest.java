/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.junit.Test;

import java.awt.Component;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.util.Set;

import static java.awt.event.KeyEvent.*;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class XtKeyboardInputTest {
    private final PicContext pic = mock(PicContext.class);
    private final XtKeyboard keyboard = new XtKeyboard(pic, 10);
    private final XtKeyboardInput input = new XtKeyboardInput(keyboard);
    private final Component source = new Component() { };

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
    public void losingFocusReleasesEveryHeldKeyExactlyOnce() {
        expectInterrupts(6);
        input.keyPressed(keyEvent(KEY_PRESSED, VK_A));
        input.keyPressed(keyEvent(KEY_PRESSED, VK_B));
        input.keyPressed(keyEvent(KEY_PRESSED, VK_C));
        input.keyReleased(keyEvent(KEY_RELEASED, VK_C));

        assertEquals(0x1e, nextScanCode());
        assertEquals(0x30, nextScanCode());
        assertEquals(0x2e, nextScanCode());
        assertEquals(0xae, nextScanCode());

        input.focusLost(new FocusEvent(source, FocusEvent.FOCUS_LOST));
        input.focusGained(new FocusEvent(source, FocusEvent.FOCUS_GAINED));
        input.focusLost(new FocusEvent(source, FocusEvent.FOCUS_LOST));
        KeyEvent physicalRelease = keyEvent(KEY_RELEASED, VK_A);
        input.keyReleased(physicalRelease);

        assertEquals(Set.of(0x9e, 0xb0), Set.of(nextScanCode(), nextScanCode()));
        assertEquals(0, nextScanCode());
        assertFalse(physicalRelease.isConsumed());
        verify(pic);
    }

    private void expectInterrupts(int count) {
        pic.raise(1);
        expectLastCall().times(count);
        replay(pic);
    }

    private KeyEvent keyEvent(int id, int key) {
        return new KeyEvent(source, id, 0, 0, key, CHAR_UNDEFINED);
    }

    private int nextScanCode() {
        keyboard.control(0xc0);
        keyboard.control(0x40);
        keyboard.advance(1);
        return keyboard.read();
    }
}
