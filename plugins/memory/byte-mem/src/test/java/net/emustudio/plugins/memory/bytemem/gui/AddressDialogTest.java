/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.plugins.memory.bytemem.api.AddressRange;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class AddressDialogTest {

    @Test
    public void testAddressCanHaveRadix() {
        assertEquals(0xFFFF, AddressDialog.parseAddress(" 0xFFFF "));
        assertEquals(256, AddressDialog.parseAddress("256"));
    }

    @Test
    public void testAddressOutsideOfMemoryIsRejected() {
        for (String text : new String[]{"", "x", "-1", "0x10000"}) {
            assertThrows(text, IllegalArgumentException.class, () -> AddressDialog.parseAddress(text));
        }
    }

    @Test
    public void testRangeCanHaveOneAddressButCannotBeReversed() {
        assertEquals(new AddressRange(5, 5), AddressDialog.parseRange("5", "5"));
        assertThrows(IllegalArgumentException.class, () -> AddressDialog.parseRange("6", "5"));
    }
}
