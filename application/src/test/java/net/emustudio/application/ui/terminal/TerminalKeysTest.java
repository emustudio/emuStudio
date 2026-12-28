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

import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import org.junit.Test;

import java.util.Optional;

import static org.junit.Assert.assertEquals;

public class TerminalKeysTest {

    @Test
    public void testCharactersNeedingShiftAreKeysWithShift() {
        assertEquals(Optional.of(Key.of('a')), TerminalKeys.toKey(new KeyStroke('a', false, false)));
        assertEquals(Optional.of(Key.of('a').withShift()), TerminalKeys.toKey(new KeyStroke('A', false, false)));
        assertEquals(Optional.of(Key.of('1').withShift()), TerminalKeys.toKey(new KeyStroke('!', false, false)));
        assertEquals(Optional.of(Key.of(Key.Code.SPACE)), TerminalKeys.toKey(new KeyStroke(' ', false, false)));
        assertEquals(Optional.of(Key.of(Key.Code.OTHER)), TerminalKeys.toKey(new KeyStroke('é', false, false)));
    }

    @Test
    public void testCtrlDoesNotChangeCharacter() {
        KeyStroke ctrlC = new KeyStroke('c', true, false);

        KeyEvent event = TerminalKeys.toEvent(ctrlC, true).orElseThrow();

        assertEquals(Key.of('c').withCtrl(), event.getKey());
        assertEquals('c', event.getCharacter());
    }

    @Test
    public void testSpecialKeysHaveNoCharacter() {
        KeyEvent event = TerminalKeys.toEvent(new KeyStroke(KeyType.ReverseTab), false).orElseThrow();

        assertEquals(Key.of(Key.Code.TAB).withShift(), event.getKey());
        assertEquals(KeyEvent.NO_CHARACTER, event.getCharacter());
    }

    @Test
    public void testEndOfInputIsNoKey() {
        assertEquals(Optional.empty(), TerminalKeys.toKey(new KeyStroke(KeyType.EOF)));
    }
}
