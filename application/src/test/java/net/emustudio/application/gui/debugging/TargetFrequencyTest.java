/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugging;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class TargetFrequencyTest {

    @Test
    public void testTargetFrequencyIsReadWithUnits() {
        assertEquals(500, TargetFrequency.parse("500"), 0);
        assertEquals(500, TargetFrequency.parse(" 500 kHz "), 0);
        assertEquals(2000, TargetFrequency.parse("2MHz"), 0);
        assertEquals(3546.895, TargetFrequency.parse("3.546895 MHz"), 0);
        assertEquals(1_500_000, TargetFrequency.parse("1.5 ghz"), 0);
        assertEquals(Double.POSITIVE_INFINITY, TargetFrequency.parse("Unlimited"), 0);
    }

    @Test
    public void testInvalidTargetFrequencyIsRejected() {
        assertThrows(NumberFormatException.class, () -> TargetFrequency.parse(""));
        assertThrows(NumberFormatException.class, () -> TargetFrequency.parse("fast"));
        assertThrows(NumberFormatException.class, () -> TargetFrequency.parse("500 Hz"));
        assertThrows(NumberFormatException.class, () -> TargetFrequency.parse("-5"));
        assertThrows(NumberFormatException.class, () -> TargetFrequency.parse("1e3"));
    }

    @Test
    public void testTargetFrequencyIsShownWithUnit() {
        assertEquals("500 kHz", TargetFrequency.format(500));
        assertEquals("2 MHz", TargetFrequency.format(2000));
        assertEquals("3.546895 MHz", TargetFrequency.format(3546.895));
        assertEquals("1.5 GHz", TargetFrequency.format(1_500_000));
        assertEquals("unlimited", TargetFrequency.format(Double.POSITIVE_INFINITY));
    }

    @Test
    public void testShownTargetFrequencyIsReadBackExactly() {
        for (double kHz : new double[]{1789.773, 5064.836, 3546.895, 0.5, 2_500_000.25}) {
            assertEquals(kHz, TargetFrequency.parse(TargetFrequency.format(kHz)), 0);
        }
        assertEquals("1.789773 MHz", TargetFrequency.format(1789.773));
    }
}
