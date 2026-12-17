/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation;

import net.emustudio.emulib.plugin.cpu.CPU;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertTrue;

/**
 * Holds a CPU call on the machine-cpu thread until the test releases it, like a CPU that notices interrupts late.
 * Closing releases the call, so declare the gate after the controller in try-with-resources.
 */
final class CpuGate implements AutoCloseable {
    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch interrupted = new CountDownLatch(1);
    private final CountDownLatch released = new CountDownLatch(1);
    private final AtomicBoolean exited = new AtomicBoolean();
    private final CPU.RunState result;

    CpuGate(CPU.RunState result) {
        this.result = result;
    }

    /** Blocks the calling CPU call, recording interrupts, and returns the configured state once released. */
    CPU.RunState hold() {
        entered.countDown();
        while (true) {
            try {
                released.await();
                exited.set(true);
                return result;
            } catch (InterruptedException ignored) {
                interrupted.countDown();
            }
        }
    }

    void awaitEntered() throws InterruptedException {
        assertTrue("CPU call did not start", entered.await(2, TimeUnit.SECONDS));
    }

    void awaitInterrupted() throws InterruptedException {
        assertTrue("CPU call was not interrupted", interrupted.await(2, TimeUnit.SECONDS));
    }

    void release() {
        released.countDown();
    }

    boolean hasExited() {
        return exited.get();
    }

    @Override
    public void close() {
        release();
    }
}
