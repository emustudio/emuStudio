/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910;

import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.plugins.device.zxspectrum.bus.api.PortDevice;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.DoubleSupplier;

/**
 * Programmable sound generator AY-3-8910: three tone channels, noise, envelope and 16 registers.
 * <p>
 * The emulation thread makes samples from passed CPU cycles. The chip has half of the CPU frequency.
 */
@ThreadSafe
public class Ay38910Chip implements PortDevice, PassedCyclesListener, AutoCloseable {
    public static final int SAMPLE_RATE = 48_000;
    public static final int CHANNELS = 2;
    public static final int MAX_VOLUME = 100;
    public static final int MAX_AMPLITUDE = (int) (Short.MAX_VALUE * 0.18);
    static final int NO_INPUT = -1;
    private static final int FRAME_SIZE = CHANNELS * Short.BYTES;
    private static final int BUFFER_SIZE = 512 * FRAME_SIZE;
    private static final int REGISTERS_COUNT = 16;
    private static final int WAVEFORM_SAMPLES = 2048;
    private static final byte IDLE_BUS = (byte) 0xFF;
    private static final int[] REGISTER_MASKS = {
            0xFF, 0x0F, 0xFF, 0x0F, 0xFF, 0x0F, 0x1F, 0xFF,
            0x1F, 0x1F, 0x1F, 0xFF, 0xFF, 0x0F, 0xFF, 0xFF
    };
    private static final double[] AMPLITUDE_LEVELS = {
            0.000000, 0.004654, 0.007721, 0.010956,
            0.016998, 0.025150, 0.037519, 0.055364,
            0.080867, 0.117825, 0.170744, 0.246387,
            0.354376, 0.516394, 0.732772, 1.000000
    };

    private final AudioSink output;
    private final PortWiring wiring;
    private final int ioPortAInput;
    private final DoubleSupplier frequencyHz;
    @GuardedBy("this")
    private final byte[] buffer = new byte[BUFFER_SIZE];
    @GuardedBy("this")
    private int length;
    @GuardedBy("this")
    private final short[] waveform = new short[WAVEFORM_SAMPLES];
    @GuardedBy("this")
    private int waveformIndex; // the oldest sample
    @GuardedBy("this")
    private final int[] registers = new int[REGISTERS_COUNT];
    @GuardedBy("this")
    private final long[] toneCounters = new long[3];
    @GuardedBy("this")
    private final boolean[] toneOutputs = new boolean[3];
    @GuardedBy("this")
    private long noiseCounter;
    @GuardedBy("this")
    private int noiseLfsr;
    @GuardedBy("this")
    private boolean noiseOutput;
    @GuardedBy("this")
    private long envelopeCounter;
    @GuardedBy("this")
    private int envelopeVolume;
    @GuardedBy("this")
    private int envelopeStep;
    @GuardedBy("this")
    private int envelopeDirection;
    @GuardedBy("this")
    private boolean envelopeHolding;
    @GuardedBy("this")
    private long samplePhase; // CPU cycles * sample rate since the last sample
    @GuardedBy("this")
    private int selectedRegister;
    @GuardedBy("this")
    private int volume = MAX_VOLUME;

    /**
     * Creates the chip.
     *
     * @param output       where to play the sound; the chip closes it
     * @param frequencyHz  frequency of the CPU
     * @param wiring       ports of the chip
     * @param ioPortAInput input of the I/O port A (0 - 255), or {@link #NO_INPUT} if I/O ports only remember values
     */
    Ay38910Chip(AudioSink output, DoubleSupplier frequencyHz, PortWiring wiring, int ioPortAInput) {
        this.output = Objects.requireNonNull(output);
        this.frequencyHz = Objects.requireNonNull(frequencyHz);
        this.wiring = Objects.requireNonNull(wiring);
        this.ioPortAInput = ioPortAInput;
        reset();
    }

    @Override
    public boolean canRead(int port) {
        return wiring.isRead(port);
    }

    @Override
    public boolean canWrite(int port) {
        return wiring.isSelect(port) || wiring.isData(port);
    }

    @Override
    public synchronized Byte read(int port) {
        if (!wiring.isRead(port)) {
            return IDLE_BUS;
        }
        if (ioPortAInput != NO_INPUT) {
            if (selectedRegister == 14) {
                return (byte) ((registers[7] & 0x40) == 0 ? ioPortAInput : registers[14] & ioPortAInput);
            }
            if (selectedRegister == 15 && (registers[7] & 0x80) == 0) {
                return IDLE_BUS;
            }
        }
        return (byte) registers[selectedRegister];
    }

    @Override
    public synchronized void write(int port, Byte value) {
        if (wiring.isSelect(port)) {
            selectedRegister = value & 0x0F;
        } else if (wiring.isData(port)) {
            registers[selectedRegister] = value & REGISTER_MASKS[selectedRegister];
            if (selectedRegister == 13) {
                restartEnvelope();
            }
        }
    }

    @Override
    public synchronized void passedCycles(long cycles) {
        long clock = Math.max(1, Math.round(frequencyHz.getAsDouble()));
        long remaining = cycles;
        while (remaining > 0) {
            long untilSample = Math.max(1, (clock - samplePhase + SAMPLE_RATE - 1) / SAMPLE_RATE);
            long step = Math.min(remaining, untilSample);
            advanceGenerators(step);
            remaining -= step;

            samplePhase += step * SAMPLE_RATE;
            if (samplePhase >= clock) {
                samplePhase = Math.min(samplePhase - clock, clock); // the frequency could change
                writeSample(mixSample());
            }
        }
    }

    public synchronized void reset() {
        Arrays.fill(registers, 0);
        Arrays.fill(toneCounters, 0);
        Arrays.fill(toneOutputs, true);
        Arrays.fill(waveform, (short) 0);
        waveformIndex = 0;
        noiseCounter = 0;
        noiseLfsr = 0x1FFFF;
        noiseOutput = true;
        envelopeCounter = 0;
        envelopeVolume = 0;
        envelopeStep = 0;
        envelopeDirection = -1;
        envelopeHolding = false;
        samplePhase = 0;
        selectedRegister = 0;
        length = 0;
        output.flushAudio();
    }

    public synchronized int getVolume() {
        return volume;
    }

    /**
     * Sets the volume.
     *
     * @param volume volume, 0 - {@value #MAX_VOLUME}
     */
    public synchronized void setVolume(int volume) {
        this.volume = volume;
    }

    /**
     * Returns the last samples of the sound.
     *
     * @return samples from the oldest one
     */
    public synchronized short[] getWaveform() {
        short[] samples = new short[waveform.length];
        int tail = waveform.length - waveformIndex;
        System.arraycopy(waveform, waveformIndex, samples, 0, tail);
        System.arraycopy(waveform, 0, samples, tail, waveformIndex);
        return samples;
    }

    @Override
    public synchronized void close() {
        flush();
        output.close();
    }

    private void advanceGenerators(long cpuCycles) {
        for (int channel = 0; channel < 3; channel++) {
            advanceTone(channel, cpuCycles);
        }
        advanceNoise(cpuCycles);
        advanceEnvelope(cpuCycles);
    }

    private void advanceTone(int channel, long cpuCycles) {
        long halfPeriod = 16L * Math.max(1, tonePeriod(channel));
        toneCounters[channel] += cpuCycles;
        long toggles = toneCounters[channel] / halfPeriod;
        if (toggles > 0) {
            toneCounters[channel] %= halfPeriod;
            if ((toggles & 1L) != 0) {
                toneOutputs[channel] = !toneOutputs[channel];
            }
        }
    }

    private void advanceNoise(long cpuCycles) {
        long stepPeriod = 32L * Math.max(1, registers[6] & 0x1F);
        noiseCounter += cpuCycles;
        long steps = noiseCounter / stepPeriod;
        if (steps == 0) {
            return;
        }
        noiseCounter %= stepPeriod;
        while (steps-- > 0) {
            int feedback = (noiseLfsr ^ (noiseLfsr >> 3)) & 0x01;
            noiseLfsr = (noiseLfsr >> 1) | (feedback << 16);
            noiseOutput = (noiseLfsr & 0x01) != 0;
        }
    }

    private void advanceEnvelope(long cpuCycles) {
        // All 16 steps take 256 * EP cycles of the chip, so one step takes 32 * EP cycles of the CPU.
        long stepPeriod = 32L * Math.max(1, envelopePeriod());
        envelopeCounter += cpuCycles;
        long steps = envelopeCounter / stepPeriod;
        if (steps == 0) {
            return;
        }
        envelopeCounter %= stepPeriod;
        while (steps-- > 0) {
            advanceEnvelopeStep();
        }
    }

    private void advanceEnvelopeStep() {
        if (envelopeHolding) {
            return;
        }

        if (envelopeStep < 15) {
            envelopeStep++;
            envelopeVolume = Math.max(0, Math.min(15, envelopeVolume + envelopeDirection));
            return;
        }

        int shape = registers[13] & 0x0F;
        boolean continueFlag = (shape & 0x08) != 0;
        boolean alternateFlag = (shape & 0x02) != 0;
        boolean holdFlag = (shape & 0x01) != 0;

        if (!continueFlag) {
            envelopeHolding = true;
            envelopeVolume = 0;
            return;
        }

        if (holdFlag) {
            envelopeHolding = true;
            envelopeVolume = alternateFlag ? initialEnvelopeVolume(shape) : finalEnvelopeVolume(shape);
            return;
        }

        if (alternateFlag) {
            envelopeDirection = -envelopeDirection;
        }

        envelopeStep = 0;
        envelopeVolume = envelopeDirection > 0 ? 0 : 15;
    }

    private void restartEnvelope() {
        envelopeCounter = 0;
        envelopeStep = 0;
        envelopeHolding = false;
        envelopeDirection = ((registers[13] & 0x04) != 0) ? 1 : -1;
        envelopeVolume = initialEnvelopeVolume(registers[13]);
    }

    private int initialEnvelopeVolume(int shape) {
        return ((shape & 0x04) != 0) ? 0 : 15;
    }

    private int finalEnvelopeVolume(int shape) {
        return ((shape & 0x04) != 0) ? 15 : 0;
    }

    private int tonePeriod(int channel) {
        int fine = registers[channel * 2];
        int coarse = registers[channel * 2 + 1] & 0x0F;
        return fine | (coarse << 8);
    }

    private int envelopePeriod() {
        return registers[11] | (registers[12] << 8);
    }

    private short mixSample() {
        double level = 0;
        for (int channel = 0; channel < 3; channel++) {
            level += channelLevel(channel);
        }
        return (short) Math.round(level / 3 * MAX_AMPLITUDE * volume / MAX_VOLUME);
    }

    private double channelLevel(int channel) {
        int amplitudeRegister = registers[8 + channel];
        int amplitude = (amplitudeRegister & 0x10) != 0 ? envelopeVolume : (amplitudeRegister & 0x0F);
        if (amplitude == 0) {
            return 0.0;
        }

        boolean toneEnabled = (registers[7] & (1 << channel)) == 0;
        boolean noiseEnabled = (registers[7] & (1 << (channel + 3))) == 0;
        if (!toneEnabled && !noiseEnabled) {
            return 0.0;
        }

        boolean gateHigh = (!toneEnabled || toneOutputs[channel]) && (!noiseEnabled || noiseOutput);
        double level = AMPLITUDE_LEVELS[amplitude];
        return gateHigh ? level : -level;
    }

    private void writeSample(short sample) {
        waveform[waveformIndex] = sample;
        waveformIndex = (waveformIndex + 1) % waveform.length;
        for (int channel = 0; channel < CHANNELS; channel++) {
            buffer[length++] = (byte) sample;
            buffer[length++] = (byte) (sample >> 8);
        }
        if (length == buffer.length) {
            flush();
        }
    }

    private void flush() {
        if (length > 0) {
            output.accept(buffer, length);
            length = 0;
        }
    }
}
