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
