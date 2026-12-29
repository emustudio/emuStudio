/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.plugin.cpu.AbstractCPUContext;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.plugins.cpu.intel8086.api.Context8086;
import net.jcip.annotations.ThreadSafe;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Context of the CPU for other plugins.
 */
@ThreadSafe
final class Context8086Impl extends AbstractCPUContext implements Context8086 {
    private static final int NO_INTERRUPT = -1;

    private final CpuImpl cpu;
    private final AtomicInteger interruptVector = new AtomicInteger(NO_INTERRUPT);

    Context8086Impl(CpuImpl cpu) {
        super(cpu);
        this.cpu = cpu;
    }

    @Override
    public Decoder getDecoder() {
        return cpu.getDecoder();
    }

    @Override
    public void signalInterrupt(int vector) {
        if (vector < 0 || vector > 0xFF) {
            throw new IllegalArgumentException("Interrupt vector must be 0 - 255: " + vector);
        }
        interruptVector.set(vector);
    }

    @Override
    public void signalNonMaskableInterrupt() {
        cpu.signalNonMaskableInterrupt();
    }

    /**
     * Takes the pending maskable interrupt vector.
     *
     * @return the vector, or -1 if no interrupt is pending
     */
    int takeInterruptVector() {
        return interruptVector.getAndSet(NO_INTERRUPT);
    }

    void clearInterrupt() {
        interruptVector.set(NO_INTERRUPT);
    }
}
