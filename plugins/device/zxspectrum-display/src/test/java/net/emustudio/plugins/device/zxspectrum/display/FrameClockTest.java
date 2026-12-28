/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.display;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static net.emustudio.plugins.device.zxspectrum.display.FrameClock.FRAME_CYCLES;
import static org.junit.Assert.assertEquals;

public class FrameClockTest {
    private final AtomicInteger frames = new AtomicInteger();
    private final FrameClock clock = new FrameClock(frames::incrementAndGet);

    @Test
    public void testFrameEndsAfter69888Cycles() {
        clock.passedCycles(FRAME_CYCLES - 4);
        assertEquals(0, frames.get());

        clock.passedCycles(4);
        assertEquals(1, frames.get());
    }

    @Test
    public void testRemainingCyclesCountInTheNextFrame() {
        clock.passedCycles(FRAME_CYCLES - 2);
        clock.passedCycles(13);
        assertEquals(1, frames.get());

        clock.passedCycles(FRAME_CYCLES - 11);
        assertEquals(2, frames.get());
    }

    @Test
    public void testManyCyclesMakeManyFrames() {
        clock.passedCycles(3 * FRAME_CYCLES + 5);
        assertEquals(3, frames.get());
    }

    @Test
    public void testResetStartsNewFrame() {
        clock.passedCycles(FRAME_CYCLES - 1);
        clock.reset();
        clock.passedCycles(1);
        assertEquals(0, frames.get());
    }
}
