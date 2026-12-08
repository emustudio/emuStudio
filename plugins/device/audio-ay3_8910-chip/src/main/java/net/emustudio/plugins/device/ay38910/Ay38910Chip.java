/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910;

import net.emustudio.plugins.cpu.intel8080.api.DecodedPortContext;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.io.audio.AudioSink;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.IntSupplier;

/**
 * AY-3-8910 Programmable Sound Generator with configurable port wiring.
 *
 * <p>The implementation models the three tone channels, shared noise generator, shared envelope
 * generator, and the 16 visible PSG registers. Register writes are timed from CPU T-states via
 * {@link CPUContext.PassedCyclesListener}, then resampled into host PCM audio at a fixed rate.
 */
public class Ay38910Chip implements DecodedPortContext, CPUContext.PassedCyclesListener, AutoCloseable {
    @Override public Class<Integer> getReadType() { return Integer.class; }
    @Override public Class<Integer> getWriteType() { return Integer.class; }
    @Override public boolean acceptsRead(int port) { return portWiring.readsRegister(port); }
    @Override public boolean acceptsWrite(int port) { return portWiring.acceptsWrite(port); }

    public static final int DEFAULT_SAMPLE_RATE = 48_000;
    public static final int CHANNELS = 2;
    public static final int BYTES_PER_SAMPLE = 2;
    public static final int FRAME_SIZE = CHANNELS * BYTES_PER_SAMPLE;
    public static final int AUDIO_DEFAULT_BATCH_FRAMES = 512;

    private static final int REGISTERS_COUNT = 16;
    private static final int DEFAULT_VOLUME = 100;
    private static final int MAX_SAMPLE_AMPLITUDE = (int) (Short.MAX_VALUE * 0.18);
    private static final int WAVEFORM_SAMPLES = 2048;

    private static final int[] REGISTER_MASKS = {
            0xFF, 0x0F, 0xFF, 0x0F, 0xFF, 0x0F, 0x1F, 0xFF,
            0x1F, 0x1F, 0x1F, 0xFF, 0xFF, 0x0F, 0xFF, 0xFF
    };

    // Common 16-step amplitude approximation used by AY/YM emulators.
    private static final double[] AMPLITUDE_LEVELS = {
            0.000000, 0.004654, 0.007721, 0.010956,
            0.016998, 0.025150, 0.037519, 0.055364,
            0.080867, 0.117825, 0.170744, 0.246387,
            0.354376, 0.516394, 0.732772, 1.000000
    };

    private final AudioSink primarySink;
    private final AyPortWiring portWiring;
    private final int ioPortAInput;
    private final int sampleRate;
    private final ByteBuffer sampleBuffer;
    private final short[] waveformBuffer = new short[WAVEFORM_SAMPLES];

    private final int[] registers = new int[REGISTERS_COUNT];
    private final long[] toneCounters = new long[3];
    private final boolean[] toneOutputs = new boolean[]{true, true, true};

    private long noiseCounter;
    private int noiseLfsr = 0x1FFFF;
    private boolean noiseOutput = true;

    private long envelopeCounter;
    private int envelopeVolume;
    private int envelopeStep;
    private int envelopeDirection;
    private boolean envelopeHolding;

    private long samplePhase;
    private int selectedRegister;
    private int volumePercent = DEFAULT_VOLUME;
    private int waveformWriteIndex;
    private boolean waveformBufferFilled;
    private final IntSupplier cpuFrequencyKHzSupplier;
    private int currentCpuClockHz;

    public Ay38910Chip(AudioSink sink, int sampleRate, IntSupplier cpuFrequencyKHzSupplier, AyPortWiring portWiring) {
        this(sink, sampleRate, cpuFrequencyKHzSupplier, portWiring, -1);
    }

    Ay38910Chip(AudioSink sink, int sampleRate, IntSupplier cpuFrequencyKHzSupplier, AyPortWiring portWiring,
                int ioPortAInput) {
        this.cpuFrequencyKHzSupplier = Objects.requireNonNull(cpuFrequencyKHzSupplier);
        this.portWiring = Objects.requireNonNull(portWiring);
        this.ioPortAInput = ioPortAInput;
        this.currentCpuClockHz = readCpuClockHz();
        if (sampleRate <= 0) {
            throw new IllegalArgumentException("Sample rate must be > 0");
        }
        this.primarySink = Objects.requireNonNull(sink);
        this.sampleRate = sampleRate;
        this.sampleBuffer = ByteBuffer.allocate(AUDIO_DEFAULT_BATCH_FRAMES * FRAME_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        reset();
    }

    private int readCpuClockHz() {
        // CPUContext#getCPUFrequency() reports kHz; the resampler needs Hz to match the sample rate.
        return Math.max(1, cpuFrequencyKHzSupplier.getAsInt()) * 1000;
    }

    @Override
    public synchronized Integer readData(int portAddress) {
        if (!portWiring.readsRegister(portAddress)) return 0xFF;
        if (ioPortAInput >= 0) {
            if (selectedRegister == 14) {
                return (registers[7] & 0x40) == 0 ? ioPortAInput : registers[14] & ioPortAInput;
            }
            if (selectedRegister == 15 && (registers[7] & 0x80) == 0) {
                return 0xFF;
            }
        }
        return registers[selectedRegister];
    }

    @Override
    public synchronized void writeData(int portAddress, Integer data) {
        if (portWiring.selectsRegister(portAddress)) {
            selectedRegister = data & 0x0F;
            return;
        }
        if (!portWiring.acceptsWrite(portAddress)) {
            return;
        }

        int value = data & REGISTER_MASKS[selectedRegister];
        registers[selectedRegister] = value;

        if (selectedRegister == 13) {
            restartEnvelope();
        }
    }

    @Override
    public String getName() {
        return "AY-3-8910";
    }

    @Override
    public synchronized void passedCycles(long cycles) {
        if (cycles <= 0) {
            return;
        }

        long remaining = cycles;
        while (remaining > 0) {
            long cyclesUntilSample = cyclesUntilNextSample();
            long step = Math.min(remaining, cyclesUntilSample);
            advanceGenerators(step);
            remaining -= step;

            samplePhase += step * sampleRate;
            if (samplePhase >= currentCpuClockHz) {
                samplePhase -= currentCpuClockHz;
                writeSample(mixSample());
            }
        }
    }

    public synchronized void reset() {
        Arrays.fill(registers, 0);
        Arrays.fill(toneCounters, 0);
        Arrays.fill(toneOutputs, true);
        Arrays.fill(waveformBuffer, (short) 0);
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
        waveformWriteIndex = 0;
        waveformBufferFilled = false;
        sampleBuffer.clear();
        primarySink.flushAudio();
        this.currentCpuClockHz = readCpuClockHz();
    }

    public synchronized int getVolumePercent() {
        return volumePercent;
    }

    public synchronized void setVolumePercent(int volumePercent) {
        this.volumePercent = Math.max(0, Math.min(100, volumePercent));
    }

    public synchronized short[] copyRecentWaveform() {
        int size = waveformBufferFilled ? waveformBuffer.length : waveformWriteIndex;
        short[] output = new short[size];
        if (size == 0) {
            return output;
        }
        if (!waveformBufferFilled) {
            System.arraycopy(waveformBuffer, 0, output, 0, size);
            return output;
        }

        int tail = waveformBuffer.length - waveformWriteIndex;
        System.arraycopy(waveformBuffer, waveformWriteIndex, output, 0, tail);
        System.arraycopy(waveformBuffer, 0, output, tail, waveformWriteIndex);
        return output;
    }

    @Override
    public synchronized void close() {
        try {
            flushSamples();
        } finally {
            primarySink.close();
        }
    }

    private long cyclesUntilNextSample() {
        long remainingPhase = currentCpuClockHz - samplePhase;
        return Math.max(1L, (remainingPhase + sampleRate - 1) / sampleRate);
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
        // fE = clock / (256 * EP) for a full 16-step ramp, so one step takes 16*EP chip clocks.
        // The chip is clocked at half the CPU rate (matching the 16*TP tone / 32*NP noise scaling),
        // hence 32*EP CPU cycles per envelope step.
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
            envelopeVolume = clampEnvelopeVolume(envelopeVolume + envelopeDirection);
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

    private int clampEnvelopeVolume(int value) {
        if (value < 0) {
            return 0;
        }
        return Math.min(value, 15);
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
        double mixed = 0.0;
        for (int channel = 0; channel < 3; channel++) {
            mixed += channelLevel(channel);
        }
        mixed /= 3.0;

        int pcm = (int) Math.round(mixed * MAX_SAMPLE_AMPLITUDE * volumePercent / 100.0);
        if (pcm > Short.MAX_VALUE) {
            pcm = Short.MAX_VALUE;
        } else if (pcm < Short.MIN_VALUE) {
            pcm = Short.MIN_VALUE;
        }
        return (short) pcm;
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

    private void writeSample(short sampleValue) {
        waveformBuffer[waveformWriteIndex] = sampleValue;
        waveformWriteIndex = (waveformWriteIndex + 1) % waveformBuffer.length;
        if (waveformWriteIndex == 0) {
            waveformBufferFilled = true;
        }
        sampleBuffer.putShort(sampleValue);
        sampleBuffer.putShort(sampleValue);
        if (!sampleBuffer.hasRemaining()) {
            flushSamples();
        }
    }

    private void flushSamples() {
        int length = sampleBuffer.position();
        if (length == 0) {
            return;
        }
        primarySink.accept(sampleBuffer.array(), length);
        sampleBuffer.clear();
    }
}
