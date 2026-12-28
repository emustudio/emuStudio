/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.spaceinvaders;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Timing of the monitor. It interrupts the CPU twice in a frame: in the middle of the picture and at its end.
 * <p>
 * Only the emulation thread passes cycles; the reset comes when the CPU does not run.
 */
class FrameClock {
    static final int LINE_CYCLES = 128;
    static final int FRAME_CYCLES = 262 * LINE_CYCLES;
    static final int MIDDLE_CYCLE = 96 * LINE_CYCLES;
    static final int PICTURE_END_CYCLE = 224 * LINE_CYCLES;
    private static final byte RST_1 = (byte) 0xCF;
    private static final byte RST_2 = (byte) 0xD7;

    private final Consumer<byte[]> interrupt;
    private final Runnable frameFinished;
    private volatile long cycle; // from the start of the frame

    /**
     * Creates the timing.
     *
     * @param interrupt     interrupts the CPU with an instruction
     * @param frameFinished called when the picture is complete
     */
    FrameClock(Consumer<byte[]> interrupt, Runnable frameFinished) {
        this.interrupt = Objects.requireNonNull(interrupt);
        this.frameFinished = Objects.requireNonNull(frameFinished);
    }

    void reset() {
        cycle = 0;
    }

    void passedCycles(long cycles) {
        long previous = cycle;
        long current = previous + cycles;
        if (previous < MIDDLE_CYCLE && current >= MIDDLE_CYCLE) {
            interrupt.accept(new byte[]{RST_1});
        }
        if (previous < PICTURE_END_CYCLE && current >= PICTURE_END_CYCLE) {
            frameFinished.run();
            interrupt.accept(new byte[]{RST_2});
        }
        cycle = current % FRAME_CYCLES;
    }
}
