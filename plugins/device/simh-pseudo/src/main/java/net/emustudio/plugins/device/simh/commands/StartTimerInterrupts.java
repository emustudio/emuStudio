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
package net.emustudio.plugins.device.simh.commands;

import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Starts timer interrupts. Every {@link SetTimerDelta#timerDelta} milliseconds of emulated time, the CPU gets the
 * instruction CALL {@link SetTimerInterruptAdr#timerInterruptHandler}.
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
        private final Context8080 cpu;
        private long cycles;

        private TimerInterrupts(Context8080 cpu) {
            this.cpu = Objects.requireNonNull(cpu);
        }

        @Override
        public void passedCycles(long passed) {
            cycles += passed;
            double frequency = cpu.getTargetFrequencyKHz();
            if (Double.isInfinite(frequency)) {
                frequency = cpu.getMeasuredFrequencyKHz(); // NaN if it is not known yet; no interrupt comes then
            }
            double period = SetTimerDelta.INS.timerDelta * frequency;
            if (cycles >= period) {
                cycles = 0;
                int address = SetTimerInterruptAdr.INS.timerInterruptHandler;
                cpu.signalInterrupt(new byte[]{(byte) 0xCD, (byte) (address & 0xFF), (byte) (address >>> 8)});
            }
        }
    }
}
