/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh.commands;

import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Starts timer interrupts. Every {@link SetTimerDelta#timerDelta} milliseconds of emulated time (or of real time if the
 * CPU frequency is unlimited), the CPU gets the instruction
 * CALL {@link SetTimerInterruptAdr#timerInterruptHandler}.
 */
public class StartTimerInterrupts implements Command {
    public final static StartTimerInterrupts INS = new StartTimerInterrupts();
    private static final Logger LOGGER = LoggerFactory.getLogger(StartTimerInterrupts.class);

    private final AtomicReference<TimerInterrupts> running = new AtomicReference<>();

    /**
     * @return true if timer interrupts are on
     */
    public boolean isRunning() {
        return running.get() != null;
    }

    @Override
    public void reset(Control control) {
        TimerInterrupts old = running.getAndSet(null);
        if (old != null) {
            old.cpu.removePassedCyclesListener(old);
        }
    }

    @Override
    public void start(Control control) {
        reset(control);
        Context8080 cpu = control.getCpu();
        if (cpu.isPassedCyclesSupported()) {
            TimerInterrupts timer = new TimerInterrupts(cpu);
            running.set(timer);
            cpu.addPassedCyclesListener(timer);
        } else {
            LOGGER.warn("SIMH: Timer interrupts need a CPU which reports passed cycles");
        }
        control.clearCommand();
    }

    // Called on the emulation thread
    private static final class TimerInterrupts implements PassedCyclesListener {
        // The time is read once per this number of cycles, because reading it after every instruction is slow
        private static final int UNLIMITED_CHECK_CYCLES = 10_000;

        private final Context8080 cpu;
        private long cycles;
        private long startNanos = System.nanoTime();

        private TimerInterrupts(Context8080 cpu) {
            this.cpu = Objects.requireNonNull(cpu);
        }

        @Override
        public void passedCycles(long passed) {
            cycles += passed;
            if (isPeriodOver()) {
                int address = SetTimerInterruptAdr.INS.timerInterruptHandler;
                cpu.signalInterrupt(new byte[]{(byte) 0xCD, (byte) (address & 0xFF), (byte) (address >>> 8)});
            }
        }

        private boolean isPeriodOver() {
            double frequency = cpu.getTargetFrequencyKHz();
            if (!Double.isInfinite(frequency)) {
                if (cycles < SetTimerDelta.INS.timerDelta * frequency) {
                    return false;
                }
                cycles = 0;
                startNanos = System.nanoTime();
                return true;
            }
            if (cycles < UNLIMITED_CHECK_CYCLES) {
                return false;
            }
            cycles = 0;
            long now = System.nanoTime();
            if (now - startNanos < TimeUnit.MILLISECONDS.toNanos(SetTimerDelta.INS.timerDelta)) {
                return false;
            }
            startNanos = now;
            return true;
        }
    }
}
