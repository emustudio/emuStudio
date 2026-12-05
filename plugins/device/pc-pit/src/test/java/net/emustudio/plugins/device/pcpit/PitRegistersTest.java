/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpit;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class PitRegistersTest {
    private static final int CONTROL = 3;

    private final Pit8253 timer = new Pit8253();

    @Before
    public void resetTimer() {
        timer.reset();
    }

    @Test
    public void controlRegisterReadsAsAllOnes() {
        timer.writeData(CONTROL, 0x30); // Channel 0, mode 0, low byte then high byte.

        int controlValue = timer.readData(CONTROL);

        assertEquals(0xff, controlValue);
    }

    @Test
    public void unsupportedCounterSelectionLeavesRunningChannelsAlone() {
        timer.writeData(CONTROL, 0x10); // Channel 0, mode 0, low byte only.
        timer.writeData(0, 2);
        timer.writeData(CONTROL, 0x50); // Channel 1, same format.
        timer.writeData(1, 3);
        timer.writeData(CONTROL, 0x90); // Channel 2, same format.
        timer.writeData(2, 4);
        timer.gate(2, true);

        timer.writeData(CONTROL, 0xff); // Selector 3 addresses no counter on the 8253.
        int channelZeroCount = timer.readData(0);
        int channelOneCount = timer.readData(1);
        int channelTwoCount = timer.readData(2);
        int channelZeroEvents = timer.advance(0, 2);
        int channelOneEvents = timer.advance(1, 3);
        int channelTwoEvents = timer.advance(2, 4);

        assertEquals(2, channelZeroCount);
        assertEquals(3, channelOneCount);
        assertEquals(4, channelTwoCount);
        assertEquals(1, channelZeroEvents);
        assertEquals(1, channelOneEvents);
        assertEquals(1, channelTwoEvents);
    }

    @Test
    public void lowByteOnlyAccessLoadsAnUnsignedEightBitCount() {
        timer.writeData(CONTROL, 0x10); // Channel 0, mode 0, low byte only.
        timer.writeData(0, 0x82);

        int earlyEvents = timer.advance(0, 1);
        int remaining = timer.readData(0);
        int terminalEvents = timer.advance(0, 129);

        assertEquals(0, earlyEvents);
        assertEquals(0x81, remaining);
        assertEquals(1, terminalEvents);
    }

    @Test
    public void highByteOnlyAccessLoadsTheCountWithAZeroLowByte() {
        timer.writeData(CONTROL, 0x20); // Channel 0, mode 0, high byte only.
        timer.writeData(0, 0x02); // Loads 0x0200.

        int earlyEvents = timer.advance(0, 511);
        int remainingHighByte = timer.readData(0);
        int terminalEvents = timer.advance(0, 1);

        assertEquals(0, earlyEvents);
        assertEquals(0, remainingHighByte);
        assertEquals(1, terminalEvents);
    }

    @Test
    public void lowThenHighAccessStartsCountingOnlyAfterBothBytesArrive() {
        timer.writeData(CONTROL, 0x30); // Channel 0, mode 0, low byte then high byte.
        timer.writeData(0, 0x02);

        int eventsWithOnlyLowByte = timer.advance(0, 2);
        boolean outputWithOnlyLowByte = timer.output(0);

        assertEquals(0, eventsWithOnlyLowByte);
        assertFalse(outputWithOnlyLowByte);

        // Complete the load of 0x0102 and advance to its last clock.
        timer.writeData(0, 0x01);
        int earlyEvents = timer.advance(0, 257);
        int terminalEvents = timer.advance(0, 1);

        assertEquals(0, earlyEvents);
        assertEquals(1, terminalEvents);
    }

    @Test
    public void countersKeepTheirOwnPendingWritesAndElapsedClocks() {
        timer.writeData(CONTROL, 0x30); // Channel 0, mode 0, low byte then high byte.
        timer.writeData(CONTROL, 0x70); // Channel 1, same format.

        // Interleave the bytes for counts 0x0103 and 0x0207.
        timer.writeData(0, 0x03);
        timer.writeData(1, 0x07);
        timer.writeData(0, 0x01);
        timer.writeData(1, 0x02);
        int channelZeroEvents = timer.advance(0, 259);
        int channelOneLowByte = timer.readData(1);
        int channelOneHighByte = timer.readData(1);

        assertEquals(1, channelZeroEvents);
        assertEquals(0x07, channelOneLowByte);
        assertEquals(0x02, channelOneHighByte);
    }

    @Test
    public void latchKeepsBothBytesAcrossABorrowAndIgnoresAnotherLatchUntilConsumed() {
        timer.writeData(CONTROL, 0x30); // Channel 0, mode 0, low byte then high byte.
        timer.writeData(0, 0x00);
        timer.writeData(0, 0x01); // Live count is 0x0100.
        timer.writeData(CONTROL, 0x00); // Latch channel 0.

        // The live count borrows across bytes while the guest reads the latch.
        timer.advance(0, 1);
        assertEquals(0x00ff, timer.snapshot().get(0).registerValue);
        int latchedLowByte = timer.readData(0);
        timer.writeData(CONTROL, 0x00); // The high byte of the first latch is still pending.
        int latchedHighByte = timer.readData(0);
        int liveLowByte = timer.readData(0);
        int liveHighByte = timer.readData(0);

        assertEquals(0x00, latchedLowByte);
        assertEquals(0x01, latchedHighByte);
        assertEquals(0xff, liveLowByte);
        assertEquals(0x00, liveHighByte);
    }

    @Test
    public void lowByteOnlyReadConsumesTheLatchInOneRead() {
        timer.writeData(CONTROL, 0x50); // Channel 1, mode 0, low byte only.
        timer.writeData(1, 5);
        timer.writeData(CONTROL, 0x40); // Latch channel 1.

        timer.advance(1, 2);
        int latchedCount = timer.readData(1);
        int liveCount = timer.readData(1);

        assertEquals(5, latchedCount);
        assertEquals(3, liveCount);
    }

    @Test
    public void newControlWordDiscardsUnfinishedReadsAndWrites() {
        timer.writeData(CONTROL, 0x30); // Channel 0, mode 0, low byte then high byte.
        timer.writeData(0, 0x34);
        timer.writeData(0, 0x12);
        timer.writeData(CONTROL, 0x00); // Leave the latched high byte unread.
        timer.readData(0);
        timer.writeData(0, 0xff); // Leave a different count half-written.

        // Reprogram the channel and supply a fresh pair of count bytes.
        timer.writeData(CONTROL, 0x30);
        timer.writeData(0, 0x78);
        timer.writeData(0, 0x56);
        int lowByte = timer.readData(0);
        int highByte = timer.readData(0);

        assertEquals(0x78, lowByte);
        assertEquals(0x56, highByte);
    }

    @Test
    public void zeroBinaryCountTakes65536ClocksToExpire() {
        timer.writeData(CONTROL, 0x30); // Channel 0, mode 0, binary.
        timer.writeData(0, 0);
        timer.writeData(0, 0);
        Pit8253.ChannelStatus loaded = timer.snapshot().get(0);

        int earlyEvents = timer.advance(0, 65_535);
        int lowByte = timer.readData(0);
        int highByte = timer.readData(0);
        int terminalEvents = timer.advance(0, 1);

        assertEquals(65_536, loaded.count);
        assertEquals(0, loaded.registerValue);
        assertEquals(0, earlyEvents);
        assertEquals(0x01, lowByte);
        assertEquals(0x00, highByte);
        assertEquals(1, terminalEvents);
    }

    @Test
    public void packedDecimalCountBorrowsAcrossDecimalDigits() {
        timer.writeData(CONTROL, 0x31); // Channel 0, mode 0, packed decimal.
        timer.writeData(0, 0x00);
        timer.writeData(0, 0x01); // Decimal 100.

        int earlyEvents = timer.advance(0, 1);
        int lowByte = timer.readData(0);
        int highByte = timer.readData(0);
        int terminalEvents = timer.advance(0, 99);

        assertEquals(0, earlyEvents);
        assertEquals(0x99, lowByte);
        assertEquals(0x00, highByte);
        assertEquals(1, terminalEvents);
    }

    @Test
    public void zeroPackedDecimalCountTakes10000ClocksToExpire() {
        timer.writeData(CONTROL, 0x31); // Channel 0, mode 0, packed decimal.
        timer.writeData(0, 0);
        timer.writeData(0, 0);
        Pit8253.ChannelStatus loaded = timer.snapshot().get(0);

        int earlyEvents = timer.advance(0, 9_999);
        int lowByte = timer.readData(0);
        int highByte = timer.readData(0);
        int terminalEvents = timer.advance(0, 1);

        assertEquals(10_000, loaded.count);
        assertEquals(0, loaded.registerValue);
        assertEquals(0, earlyEvents);
        assertEquals(0x01, lowByte);
        assertEquals(0x00, highByte);
        assertEquals(1, terminalEvents);
    }

    @Test
    public void statusShowsEachChannelsModeAndCurrentCount() {
        timer.writeData(CONTROL, 0x30); // Channel 0, mode 0, binary count 0x0100.
        timer.writeData(0, 0x00);
        timer.writeData(0, 0x01);
        timer.writeData(CONTROL, 0x55); // Channel 1, mode 2, decimal count 20.
        timer.writeData(1, 0x20);
        timer.writeData(CONTROL, 0x96); // Channel 2, mode 3, binary count 6.
        timer.writeData(2, 6);
        timer.gate(2, true);
        timer.advance(0, 1);
        timer.advance(1, 1);
        timer.advance(2, 1);

        List<Pit8253.ChannelStatus> channels = timer.snapshot();

        assertEquals(3, channels.size());
        assertStatus(channels.get(0), 0, false, 255, 0x00ff);
        assertStatus(channels.get(1), 2, true, 19, 0x0019);
        assertStatus(channels.get(2), 3, false, 4, 0x0004);
    }

    private static void assertStatus(Pit8253.ChannelStatus status, int mode, boolean bcd, int count,
                                     int registerValue) {
        assertEquals(mode, status.mode);
        assertEquals(bcd, status.bcd);
        assertEquals(count, status.count);
        assertEquals(registerValue, status.registerValue);
    }
}
