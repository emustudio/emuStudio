/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.emulib.ui.GUI;
import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import net.emustudio.plugins.memory.bytemem.api.AddressRange;
import org.junit.Test;

import static org.easymock.EasyMock.createNiceMock;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class AddressDialogTest {
    private final AddressDialog dialog = new AddressDialog(createNiceMock(GUI.class), new MemoryContextImpl(1, 0));

    @Test
    public void testAddressCanHaveRadix() {
        assertEquals(0xFFFF, dialog.parseAddress(" 0xFFFF "));
        assertEquals(256, dialog.parseAddress("256"));
    }

    @Test
    public void testAddressOutsideOfMemoryIsRejected() {
        for (String text : new String[]{"", "x", "-1", "0x10000"}) {
            assertThrows(text, IllegalArgumentException.class, () -> dialog.parseAddress(text));
        }
    }

    @Test
    public void testRangeCanHaveOneAddressButCannotBeReversed() {
        assertEquals(new AddressRange(5, 5), dialog.parseRange("5", "5"));
        assertThrows(IllegalArgumentException.class, () -> dialog.parseRange("6", "5"));
    }

    @Test
    public void testAddressesOfLargeMemoryAreAccepted() {
        AddressDialog large = new AddressDialog(createNiceMock(GUI.class), new MemoryContextImpl(0x100000, 1, 0));

        assertEquals(0xFFFFF, large.parseAddress("0xFFFFF"));
        assertThrows(IllegalArgumentException.class, () -> large.parseAddress("0x100000"));
    }
}
