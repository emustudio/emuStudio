/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
