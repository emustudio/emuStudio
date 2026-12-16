/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpit;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class Pit8253Test {
    private static final int CONTROL = 3;

    private final Pit8253 timer = new Pit8253();

    private static void assertStatus(Pit8253.ChannelStatus status, int mode, boolean bcd, int count,
                                     int registerValue) {
        assertEquals(mode, status.mode);
        assertEquals(bcd, status.bcd);
        assertEquals(count, status.count);
        assertEquals(registerValue, status.registerValue);
    }

    @Test
    public void controlRegisterReadsAsAllOnes() {
        timer.writeData(CONTROL, 0x30);

        assertEquals(0xff, read(CONTROL));
    }

    @Test
    public void unsupportedCounterSelectionLeavesRunningChannelsAlone() {
        load(0, 0, 2);
        load(1, 0, 3);
        load(2, 0, 4);
        timer.gate(2, true);

        timer.writeData(CONTROL, 0xff); // Selector 3 addresses no counter on the 8253.

        assertEquals(2, read(0));
        assertEquals(3, read(1));
        assertEquals(4, read(2));
        assertEquals(1, timer.advance(0, 2));
        assertEquals(1, timer.advance(1, 3));
        assertEquals(1, timer.advance(2, 4));
    }

    @Test
    public void lowByteOnlyAccessLoadsAnUnsignedEightBitCount() {
        load(0, 0, 0x82);

        assertEquals(0, timer.advance(0, 1));
        assertEquals(0x81, read(0));
        assertEquals(1, timer.advance(0, 129));
    }

    @Test
    public void highByteOnlyAccessLoadsTheCountWithAZeroLowByte() {
        timer.writeData(CONTROL, 0x20); // Channel 0, mode 0, high byte only.
        timer.writeData(0, 0x02);

        assertEquals(0, timer.advance(0, 511));
        assertEquals(0, read(0));
        assertEquals(1, timer.advance(0, 1));
    }

    @Test
    public void lowThenHighAccessStartsCountingOnlyAfterBothBytesArrive() {
        timer.writeData(CONTROL, 0x30); // Channel 0, mode 0, low byte then high byte.
        timer.writeData(0, 0x02);

        assertEquals(0, timer.advance(0, 2));
        assertFalse(timer.output(0));

        timer.writeData(0, 0x01);
        assertEquals(0, timer.advance(0, 257));
        assertEquals(1, timer.advance(0, 1));
    }

    @Test
    public void countersKeepTheirOwnPendingWritesAndElapsedClocks() {
        timer.writeData(CONTROL, 0x30); // Channel 0, mode 0, low byte then high byte.
        timer.writeData(CONTROL, 0x70); // Channel 1, same format.

        timer.writeData(0, 0x03);
        timer.writeData(1, 0x07);
        timer.writeData(0, 0x01);
        timer.writeData(1, 0x02);

        assertEquals(1, timer.advance(0, 259));
        assertEquals(0x07, read(1));
        assertEquals(0x02, read(1));
    }

    @Test
    public void latchKeepsBothBytesAcrossABorrowAndIgnoresAnotherLatchUntilConsumed() {
        timer.writeData(CONTROL, 0x30); // Channel 0, mode 0, low byte then high byte.
        timer.writeData(0, 0x00);
        timer.writeData(0, 0x01);
        timer.writeData(CONTROL, 0x00); // Latch 0x0100.

        timer.advance(0, 1);
        assertEquals("Live count borrowed", 0x00ff, timer.snapshot().get(0).registerValue);
        assertEquals(0x00, read(0));
        timer.writeData(CONTROL, 0x00); // Ignored: the latched high byte is still pending.
        assertEquals(0x01, read(0));
        assertEquals(0xff, read(0));
        assertEquals(0x00, read(0));
    }

    @Test
    public void lowByteOnlyReadConsumesTheLatchInOneRead() {
        load(1, 0, 5);
        timer.writeData(CONTROL, 0x40); // Latch channel 1.

        timer.advance(1, 2);

        assertEquals(5, read(1));
        assertEquals(3, read(1));
    }

    @Test
    public void newControlWordDiscardsUnfinishedReadsAndWrites() {
        timer.writeData(CONTROL, 0x30); // Channel 0, mode 0, low byte then high byte.
        timer.writeData(0, 0x34);
        timer.writeData(0, 0x12);
        timer.writeData(CONTROL, 0x00);
        read(0); // Leave the latched high byte unread.
        timer.writeData(0, 0xff); // Leave another count half-written.

        timer.writeData(CONTROL, 0x30);
        timer.writeData(0, 0x78);
        timer.writeData(0, 0x56);

        assertEquals(0x78, read(0));
        assertEquals(0x56, read(0));
    }

    @Test
    public void zeroCountLasts65536BinaryOr10000DecimalClocks() {
        assertZeroCountLasts(0x30, 65_536);
        assertZeroCountLasts(0x31, 10_000);
    }

    @Test
    public void packedDecimalCountBorrowsAcrossDecimalDigits() {
        timer.writeData(CONTROL, 0x31); // Channel 0, mode 0, packed decimal.
        timer.writeData(0, 0x00);
        timer.writeData(0, 0x01);

        assertEquals(0, timer.advance(0, 1));
        assertEquals(0x99, read(0));
        assertEquals(0x00, read(0));
        assertEquals(1, timer.advance(0, 99));
    }

    @Test
    public void statusShowsEachChannelsModeAndCurrentCount() {
        timer.writeData(CONTROL, 0x30); // Channel 0, mode 0, binary count 0x0100.
        timer.writeData(0, 0x00);
        timer.writeData(0, 0x01);
        timer.writeData(CONTROL, 0x55); // Channel 1, mode 2, decimal count 20.
        timer.writeData(1, 0x20);
        load(2, 3, 6);
        timer.gate(2, true);
        for (int channel = 0; channel < 3; channel++) timer.advance(channel, 1);

        List<Pit8253.ChannelStatus> channels = timer.snapshot();

        assertEquals(3, channels.size());
        assertStatus(channels.get(0), 0, false, 255, 0x00ff);
        assertStatus(channels.get(1), 2, true, 19, 0x0019);
        assertStatus(channels.get(2), 3, false, 4, 0x0004);
    }

    @Test
    public void nonPositiveClockBatchesLeaveTheCurrentCountAlone() {
        load(0, 0, 3);
        timer.advance(0, 1);

        assertEquals(0, timer.advance(0, 0));
        assertEquals(0, timer.advance(0, -4));
        assertEquals(2, read(0));
    }

    @Test
    public void periodicAndStrobeModesIdleHighBeforeLoadingACount() {
        timer.gate(2, true);

        configure(0, 2);
        configure(1, 3);
        configure(2, 4);

        assertTrue("Rate generator", timer.output(0));
        assertTrue("Square wave", timer.output(1));
        assertTrue("Software strobe", timer.output(2));
    }

    @Test
    public void mode0RaisesOutputOnceAtTerminalCount() {
        load(0, 0, 3);

        assertEquals(0, timer.advance(0, 2));
        assertFalse(timer.output(0));
        assertEquals(1, timer.advance(0, 1));
        assertTrue(timer.output(0));
        assertEquals(0, timer.advance(0, 20));
        assertTrue(timer.output(0));
    }

    @Test
    public void mode0ResumesFromThePausedCountWhenGateRises() {
        load(0, 0, 4);
        timer.advance(0, 3);

        timer.gate(0, false);
        assertEquals(0, timer.advance(0, 20));
        assertEquals(1, read(0));
        timer.gate(0, true);
        assertEquals(1, timer.advance(0, 1));
    }

    @Test
    public void mode1WaitsForARisingGateThenFinishesWithGateLow() {
        load(0, 1, 3);

        timer.gate(0, true); // The gate is already high, so this is no rising edge.
        assertEquals(0, timer.advance(0, 10));
        assertTrue(timer.output(0));

        timer.gate(0, false);
        timer.gate(0, true);
        assertFalse(timer.output(0));
        timer.gate(0, false);
        assertEquals(0, timer.advance(0, 2));
        assertEquals(1, timer.advance(0, 1));
        assertTrue(timer.output(0));
    }

    @Test
    public void mode1RisingGateRestartsAnActiveOneShot() {
        load(2, 1, 4);
        timer.gate(2, true);
        timer.advance(2, 3);

        timer.gate(2, false);
        timer.gate(2, true);

        assertEquals(0, timer.advance(2, 3));
        assertFalse(timer.output(2));
        assertEquals(1, timer.advance(2, 1));
    }

    @Test
    public void mode2PulsesLowDuringTheLastClockOfEachPeriod() {
        load(0, 2, 4);

        assertEquals(0, timer.advance(0, 2));
        assertTrue(timer.output(0));
        assertEquals(0, timer.advance(0, 1));
        assertFalse(timer.output(0));
        assertEquals(1, timer.advance(0, 1));
        assertTrue(timer.output(0));
        assertEquals("Reloaded", 4, read(0));
    }

    @Test
    public void mode2BatchedClocksCountEveryPeriodAndPreserveTheRemainder() {
        load(0, 2, 5);
        timer.advance(0, 2);

        assertEquals(3, timer.advance(0, 14));
        assertEquals(4, read(0));
        assertEquals(1, timer.advance(0, 4));
    }

    @Test
    public void mode2LowGateEndsThePulseAndRisingGateRestartsThePeriod() {
        load(0, 2, 4);
        timer.advance(0, 3); // Output is pulsing low.

        timer.gate(0, false);
        assertTrue(timer.output(0));
        assertEquals(0, timer.advance(0, 20));
        timer.gate(0, true);
        assertEquals(0, timer.advance(0, 3));
        assertFalse(timer.output(0));
        assertEquals(1, timer.advance(0, 1));
    }

    @Test
    public void mode3EvenCountSplitsHighAndLowPhasesEqually() {
        load(0, 3, 6);

        assertEquals(0, timer.advance(0, 2));
        assertTrue(timer.output(0));
        assertEquals(2, read(0));
        assertEquals(0, timer.advance(0, 1));
        assertFalse(timer.output(0));
        assertEquals(6, read(0));
        assertEquals(0, timer.advance(0, 2));
        assertFalse(timer.output(0));
        assertEquals(1, timer.advance(0, 1));
        assertTrue(timer.output(0));
    }

    @Test
    public void mode3OddCountKeepsOutputHighForOneExtraClock() {
        load(0, 3, 5);

        timer.advance(0, 2);
        assertTrue(timer.output(0));
        timer.advance(0, 1);
        assertFalse(timer.output(0));
        timer.advance(0, 1);
        assertFalse(timer.output(0));
        assertEquals(1, timer.advance(0, 1));
        assertTrue(timer.output(0));
    }

    @Test
    public void mode3RisingGateRestartsTheHighPhase() {
        load(0, 3, 6);
        timer.advance(0, 4); // Low phase.

        timer.gate(0, false);
        assertTrue(timer.output(0));
        assertEquals(0, timer.advance(0, 20));
        timer.gate(0, true);
        assertEquals(0, timer.advance(0, 2));
        assertTrue(timer.output(0));
        timer.advance(0, 1);
        assertFalse(timer.output(0));
    }

    @Test
    public void mode4SoftwareLoadProducesAOneClockLowStrobe() {
        load(0, 4, 3);

        assertEquals(0, timer.advance(0, 2));
        assertTrue(timer.output(0));
        assertEquals(1, timer.advance(0, 1));
        assertFalse(timer.output(0));
        assertEquals(0, timer.advance(0, 1));
        assertTrue(timer.output(0));
    }

    @Test
    public void mode4GatePausesTheCountdownWithoutReloadingIt() {
        load(0, 4, 3);
        timer.advance(0, 2);

        timer.gate(0, false);
        assertEquals(0, timer.advance(0, 10));
        assertTrue(timer.output(0));
        timer.gate(0, true);
        assertEquals(1, timer.advance(0, 1));
        assertFalse(timer.output(0));
    }

    @Test
    public void mode5ProducesAOneClockLowStrobeAfterARisingGate() {
        load(2, 5, 3);

        assertEquals(0, timer.advance(2, 10));
        assertTrue(timer.output(2));

        timer.gate(2, true);
        timer.gate(2, false); // The rising edge already started the countdown.
        assertEquals(0, timer.advance(2, 2));
        assertTrue(timer.output(2));
        assertEquals(1, timer.advance(2, 1));
        assertFalse(timer.output(2));
        assertEquals(0, timer.advance(2, 1));
        assertTrue(timer.output(2));
    }

    @Test
    public void mode6And7SelectTheRateGeneratorAndSquareWaveRespectively() {
        load(0, 6, 4);
        load(1, 7, 4);

        timer.advance(0, 2);
        timer.advance(1, 2);

        assertTrue("Mode 6 acts as mode 2", timer.output(0));
        assertFalse("Mode 7 acts as mode 3", timer.output(1));
        assertEquals(1, timer.advance(0, 2));
        assertEquals(1, timer.advance(1, 2));
    }

    /**
     * Selects binary counting with low-byte-only access.
     */
    private void configure(int channel, int mode) {
        timer.writeData(CONTROL, channel << 6 | 0x10 | mode << 1);
    }

    private void load(int channel, int mode, int count) {
        configure(channel, mode);
        timer.writeData(channel, count);
    }

    private int read(int port) {
        return timer.readData(port);
    }

    private void assertZeroCountLasts(int control, int clocks) {
        timer.writeData(CONTROL, control);
        timer.writeData(0, 0);
        timer.writeData(0, 0);
        Pit8253.ChannelStatus loaded = timer.snapshot().get(0);

        assertEquals(clocks, loaded.count);
        assertEquals(0, loaded.registerValue);
        assertEquals(0, timer.advance(0, clocks - 1));
        assertEquals(0x01, read(0));
        assertEquals(0x00, read(0));
        assertEquals(1, timer.advance(0, 1));
    }
}
