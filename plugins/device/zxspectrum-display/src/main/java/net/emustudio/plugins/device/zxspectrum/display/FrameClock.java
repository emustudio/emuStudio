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

import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.jcip.annotations.ThreadSafe;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Counts CPU cycles and calls the frame action after each frame of the ZX Spectrum 48K.
 */
@ThreadSafe
public class FrameClock implements PassedCyclesListener {
    /**
     * CPU cycles in a frame: 312 lines of 224 cycles, which is 50 frames per second at 3.5 MHz.
     */
    public static final long FRAME_CYCLES = 69888;

    private final AtomicLong cycles = new AtomicLong();
    private final Runnable frame;

    /**
     * Creates the clock.
     *
     * @param frame action called on the thread which reports the cycles
     */
    public FrameClock(Runnable frame) {
        this.frame = frame;
    }

    @Override
    public void passedCycles(long passed) {
        long total = cycles.addAndGet(passed);
        while (total >= FRAME_CYCLES) {
            total = cycles.addAndGet(-FRAME_CYCLES);
            frame.run();
        }
    }

    /**
     * Starts a new frame.
     */
    public void reset() {
        cycles.set(0);
    }
}
