/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpit;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PitTimingTest {
    private static final int CONTROL = 3;

    private final Pit8253 timer = new Pit8253();

    @Before
    public void resetTimer() {
        timer.reset();
    }

    @Test
    public void nonPositiveClockBatchesLeaveTheCurrentCountAlone() {
        timer.writeData(CONTROL, 0x10); // Channel 0, mode 0, low byte only.
        timer.writeData(0, 3);
        timer.advance(0, 1);

        int zeroClockEvents = timer.advance(0, 0);
        int negativeClockEvents = timer.advance(0, -4);
        int remaining = timer.readData(0);

        assertEquals(0, zeroClockEvents);
        assertEquals(0, negativeClockEvents);
        assertEquals(2, remaining);
    }

    @Test
    public void periodicAndStrobeModesIdleHighBeforeLoadingACount() {
        timer.gate(2, true); // Keep every gate high so the outputs reflect the configured modes.

        timer.writeData(CONTROL, 0x14); // Channel 0, mode 2.
        timer.writeData(CONTROL, 0x56); // Channel 1, mode 3.
        timer.writeData(CONTROL, 0x98); // Channel 2, mode 4.
        boolean rateGeneratorOutput = timer.output(0);
        boolean squareWaveOutput = timer.output(1);
        boolean strobeOutput = timer.output(2);

        assertTrue("Rate generator waits high for a count", rateGeneratorOutput);
        assertTrue("Square wave waits high for a count", squareWaveOutput);
        assertTrue("Software strobe waits high for a count", strobeOutput);
    }

    @Test
    public void mode0RaisesOutputOnceAtTerminalCount() {
        timer.writeData(CONTROL, 0x10); // Channel 0, mode 0, low byte only.
        timer.writeData(0, 3);

        // The output stays low through the clock before terminal count.
        int earlyEvents = timer.advance(0, 2);
        boolean outputBeforeTerminal = timer.output(0);

        assertEquals(0, earlyEvents);
        assertFalse(outputBeforeTerminal);

        // The final clock raises the output and later clocks produce no new event.
        int terminalEvents = timer.advance(0, 1);
        boolean outputAtTerminal = timer.output(0);
        int laterEvents = timer.advance(0, 20);
        boolean outputAfterTerminal = timer.output(0);

        assertEquals(1, terminalEvents);
        assertTrue(outputAtTerminal);
        assertEquals(0, laterEvents);
        assertTrue(outputAfterTerminal);
    }

    @Test
    public void mode0ResumesFromThePausedCountWhenGateRises() {
        timer.writeData(CONTROL, 0x10); // Channel 0, mode 0, low byte only.
        timer.writeData(0, 4);
        timer.advance(0, 3);

        timer.gate(0, false);
        int eventsWhilePaused = timer.advance(0, 20);
        int pausedCount = timer.readData(0);
        timer.gate(0, true);
        int eventsAfterResume = timer.advance(0, 1);

        assertEquals(0, eventsWhilePaused);
        assertEquals(1, pausedCount);
        assertEquals(1, eventsAfterResume);
    }

    @Test
    public void mode1WaitsForARisingGateThenFinishesWithGateLow() {
        timer.writeData(CONTROL, 0x12); // Channel 0, mode 1, low byte only.
        timer.writeData(0, 3);

        // Writing high again to a gate already high cannot trigger the one-shot.
        timer.gate(0, true);
        int untriggeredEvents = timer.advance(0, 10);
        boolean idleOutput = timer.output(0);

        assertEquals(0, untriggeredEvents);
        assertTrue(idleOutput);

        // A rising edge starts the one-shot. Dropping the gate leaves it running.
        timer.gate(0, false);
        timer.gate(0, true);
        boolean triggeredOutput = timer.output(0);
        timer.gate(0, false);
        int earlyEvents = timer.advance(0, 2);
        int terminalEvents = timer.advance(0, 1);
        boolean terminalOutput = timer.output(0);

        assertFalse(triggeredOutput);
        assertEquals(0, earlyEvents);
        assertEquals(1, terminalEvents);
        assertTrue(terminalOutput);
    }

    @Test
    public void mode1RisingGateRestartsAnActiveOneShot() {
        timer.writeData(CONTROL, 0x92); // Channel 2, mode 1, low byte only.
        timer.writeData(2, 4);
        timer.gate(2, true);
        timer.advance(2, 3); // The first trigger has one clock left.

        timer.gate(2, false);
        timer.gate(2, true);
        int earlyEvents = timer.advance(2, 3);
        boolean outputBeforeTerminal = timer.output(2);
        int terminalEvents = timer.advance(2, 1);

        assertEquals(0, earlyEvents);
        assertFalse(outputBeforeTerminal);
        assertEquals(1, terminalEvents);
    }

    @Test
    public void mode2PulsesLowDuringTheLastClockOfEachPeriod() {
        timer.writeData(CONTROL, 0x14); // Channel 0, mode 2, low byte only.
        timer.writeData(0, 4);

        // The last count is the low pulse. The next clock reloads the counter.
        int eventsBeforePulse = timer.advance(0, 2);
        boolean outputBeforePulse = timer.output(0);
        int eventsAtPulse = timer.advance(0, 1);
        boolean outputAtPulse = timer.output(0);
        int eventsAtReload = timer.advance(0, 1);
        boolean outputAtReload = timer.output(0);
        int reloadedCount = timer.readData(0);

        assertEquals(0, eventsBeforePulse);
        assertTrue(outputBeforePulse);
        assertEquals(0, eventsAtPulse);
        assertFalse(outputAtPulse);
        assertEquals(1, eventsAtReload);
        assertTrue(outputAtReload);
        assertEquals(4, reloadedCount);
    }

    @Test
    public void mode2BatchedClocksCountEveryPeriodAndPreserveTheRemainder() {
        timer.writeData(CONTROL, 0x14); // Channel 0, mode 2, low byte only.
        timer.writeData(0, 5);
        timer.advance(0, 2); // Begin the batch three clocks before the next reload.

        int batchedEvents = timer.advance(0, 14);
        int remaining = timer.readData(0);
        int eventsAtNextReload = timer.advance(0, 4);

        assertEquals(3, batchedEvents);
        assertEquals(4, remaining);
        assertEquals(1, eventsAtNextReload);
    }

    @Test
    public void mode2LowGateEndsThePulseAndRisingGateRestartsThePeriod() {
        timer.writeData(CONTROL, 0x14); // Channel 0, mode 2, low byte only.
        timer.writeData(0, 4);
        timer.advance(0, 3); // The output is pulsing low with one count left.

        timer.gate(0, false);
        boolean outputWhileDisabled = timer.output(0);
        int disabledEvents = timer.advance(0, 20);
        timer.gate(0, true);
        int earlyEvents = timer.advance(0, 3);
        boolean outputAtNewPulse = timer.output(0);
        int terminalEvents = timer.advance(0, 1);

        assertTrue(outputWhileDisabled);
        assertEquals(0, disabledEvents);
        assertEquals(0, earlyEvents);
        assertFalse(outputAtNewPulse);
        assertEquals(1, terminalEvents);
    }

    @Test
    public void mode3EvenCountSplitsHighAndLowPhasesEqually() {
        timer.writeData(CONTROL, 0x16); // Channel 0, mode 3, low byte only.
        timer.writeData(0, 6);

        // At the last high clock, the visible count is two. The low phase starts at six.
        int highPhaseEvents = timer.advance(0, 2);
        boolean highPhaseOutput = timer.output(0);
        int countBeforeHalfPeriod = timer.readData(0);
        int halfPeriodEvents = timer.advance(0, 1);
        boolean outputAtHalfPeriod = timer.output(0);
        int countAtHalfPeriod = timer.readData(0);

        assertEquals(0, highPhaseEvents);
        assertTrue(highPhaseOutput);
        assertEquals(2, countBeforeHalfPeriod);
        assertEquals(0, halfPeriodEvents);
        assertFalse(outputAtHalfPeriod);
        assertEquals(6, countAtHalfPeriod);

        // The low phase also lasts three clocks and the full period produces one event.
        int lowPhaseEvents = timer.advance(0, 2);
        boolean lowPhaseOutput = timer.output(0);
        int fullPeriodEvents = timer.advance(0, 1);
        boolean outputAtFullPeriod = timer.output(0);

        assertEquals(0, lowPhaseEvents);
        assertFalse(lowPhaseOutput);
        assertEquals(1, fullPeriodEvents);
        assertTrue(outputAtFullPeriod);
    }

    @Test
    public void mode3OddCountKeepsOutputHighForOneExtraClock() {
        timer.writeData(CONTROL, 0x16); // Channel 0, mode 3, low byte only.
        timer.writeData(0, 5);

        timer.advance(0, 2);
        boolean outputAfterTwoClocks = timer.output(0);
        timer.advance(0, 1);
        boolean outputAfterThreeClocks = timer.output(0);
        timer.advance(0, 1);
        boolean outputAfterFourClocks = timer.output(0);
        int fullPeriodEvents = timer.advance(0, 1);
        boolean outputAfterFiveClocks = timer.output(0);

        assertTrue(outputAfterTwoClocks);
        assertFalse(outputAfterThreeClocks);
        assertFalse(outputAfterFourClocks);
        assertEquals(1, fullPeriodEvents);
        assertTrue(outputAfterFiveClocks);
    }

    @Test
    public void mode3RisingGateRestartsTheHighPhase() {
        timer.writeData(CONTROL, 0x16); // Channel 0, mode 3, low byte only.
        timer.writeData(0, 6);
        timer.advance(0, 4); // Begin in the low phase.

        timer.gate(0, false);
        boolean outputWhileDisabled = timer.output(0);
        int disabledEvents = timer.advance(0, 20);
        timer.gate(0, true);
        int highPhaseEvents = timer.advance(0, 2);
        boolean highPhaseOutput = timer.output(0);
        timer.advance(0, 1);
        boolean outputAtHalfPeriod = timer.output(0);

        assertTrue(outputWhileDisabled);
        assertEquals(0, disabledEvents);
        assertEquals(0, highPhaseEvents);
        assertTrue(highPhaseOutput);
        assertFalse(outputAtHalfPeriod);
    }

    @Test
    public void mode4SoftwareLoadProducesAOneClockLowStrobe() {
        timer.writeData(CONTROL, 0x18); // Channel 0, mode 4, low byte only.
        timer.writeData(0, 3);

        int earlyEvents = timer.advance(0, 2);
        boolean outputBeforeStrobe = timer.output(0);
        int strobeEvents = timer.advance(0, 1);
        boolean outputAtStrobe = timer.output(0);
        int laterEvents = timer.advance(0, 1);
        boolean outputAfterStrobe = timer.output(0);

        assertEquals(0, earlyEvents);
        assertTrue(outputBeforeStrobe);
        assertEquals(1, strobeEvents);
        assertFalse(outputAtStrobe);
        assertEquals(0, laterEvents);
        assertTrue(outputAfterStrobe);
    }

    @Test
    public void mode4GatePausesTheCountdownWithoutReloadingIt() {
        timer.writeData(CONTROL, 0x18); // Channel 0, mode 4, low byte only.
        timer.writeData(0, 3);
        timer.advance(0, 2); // One clock remains before the strobe.

        timer.gate(0, false);
        int pausedEvents = timer.advance(0, 10);
        boolean pausedOutput = timer.output(0);
        timer.gate(0, true);
        int resumedEvents = timer.advance(0, 1);
        boolean strobeOutput = timer.output(0);

        assertEquals(0, pausedEvents);
        assertTrue(pausedOutput);
        assertEquals(1, resumedEvents);
        assertFalse(strobeOutput);
    }

    @Test
    public void mode5ProducesAOneClockLowStrobeAfterARisingGate() {
        timer.writeData(CONTROL, 0x9a); // Channel 2, mode 5, low byte only.
        timer.writeData(2, 3);

        int untriggeredEvents = timer.advance(2, 10);
        boolean idleOutput = timer.output(2);

        assertEquals(0, untriggeredEvents);
        assertTrue(idleOutput);

        // The rising edge starts the strobe countdown even if the gate falls again.
        timer.gate(2, true);
        timer.gate(2, false);
        int earlyEvents = timer.advance(2, 2);
        boolean outputBeforeStrobe = timer.output(2);
        int strobeEvents = timer.advance(2, 1);
        boolean outputAtStrobe = timer.output(2);
        int laterEvents = timer.advance(2, 1);
        boolean outputAfterStrobe = timer.output(2);

        assertEquals(0, earlyEvents);
        assertTrue(outputBeforeStrobe);
        assertEquals(1, strobeEvents);
        assertFalse(outputAtStrobe);
        assertEquals(0, laterEvents);
        assertTrue(outputAfterStrobe);
    }

    @Test
    public void mode6And7SelectTheRateGeneratorAndSquareWaveRespectively() {
        timer.writeData(CONTROL, 0x1c); // Channel 0, mode 6 aliases mode 2.
        timer.writeData(0, 4);
        timer.writeData(CONTROL, 0x5e); // Channel 1, mode 7 aliases mode 3.
        timer.writeData(1, 4);

        // Halfway through a four-clock period, only the square wave has gone low.
        timer.advance(0, 2);
        timer.advance(1, 2);
        boolean mode6Output = timer.output(0);
        boolean mode7Output = timer.output(1);
        int mode6TerminalEvents = timer.advance(0, 2);
        int mode7TerminalEvents = timer.advance(1, 2);

        assertTrue(mode6Output);
        assertFalse(mode7Output);
        assertEquals(1, mode6TerminalEvents);
        assertEquals(1, mode7TerminalEvents);
    }
}
