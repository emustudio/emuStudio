/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugging;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class StatusPanelTest {

    @Test
    public void testTargetFrequencyIsReadWithUnits() {
        assertEquals(500, StatusPanel.parseTarget("500"), 0);
        assertEquals(500, StatusPanel.parseTarget(" 500 kHz "), 0);
        assertEquals(2000, StatusPanel.parseTarget("2MHz"), 0);
        assertEquals(3546.895, StatusPanel.parseTarget("3.546895 MHz"), 0);
        assertEquals(1_500_000, StatusPanel.parseTarget("1.5 ghz"), 0);
        assertEquals(Double.POSITIVE_INFINITY, StatusPanel.parseTarget("Unlimited"), 0);
    }

    @Test
    public void testInvalidTargetFrequencyIsRejected() {
        assertThrows(NumberFormatException.class, () -> StatusPanel.parseTarget(""));
        assertThrows(NumberFormatException.class, () -> StatusPanel.parseTarget("fast"));
        assertThrows(NumberFormatException.class, () -> StatusPanel.parseTarget("500 Hz"));
        assertThrows(NumberFormatException.class, () -> StatusPanel.parseTarget("-5"));
        assertThrows(NumberFormatException.class, () -> StatusPanel.parseTarget("1e3"));
    }

    @Test
    public void testTargetFrequencyIsShownWithUnit() {
        assertEquals("500 kHz", StatusPanel.formatTarget(500));
        assertEquals("2 MHz", StatusPanel.formatTarget(2000));
        assertEquals("3.546895 MHz", StatusPanel.formatTarget(3546.895));
        assertEquals("1.5 GHz", StatusPanel.formatTarget(1_500_000));
        assertEquals("unlimited", StatusPanel.formatTarget(Double.POSITIVE_INFINITY));
    }

    @Test
    public void testShownTargetFrequencyIsReadBackExactly() {
        for (double kHz : new double[]{1789.773, 5064.836, 3546.895, 0.5, 2_500_000.25}) {
            assertEquals(kHz, StatusPanel.parseTarget(StatusPanel.formatTarget(kHz)), 0);
        }
        assertEquals("1.789773 MHz", StatusPanel.formatTarget(1789.773));
    }
}
