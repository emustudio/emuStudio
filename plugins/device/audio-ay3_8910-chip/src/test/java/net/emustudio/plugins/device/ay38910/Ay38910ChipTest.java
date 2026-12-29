/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910;

import net.emustudio.emulib.io.audio.AudioSink;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class Ay38910ChipTest {
    private static final int CPU_CLOCK_HZ = 3_500_000;
    private static final int SPECTRUM_SELECT = 0xFFFD;
    private static final int SPECTRUM_DATA = 0xBFFD;

    private static void writeRegister(Ay38910Chip chip, int register, int value) {
        writeRegister(chip, SPECTRUM_DATA, register, value);
    }

    private static void writeRegister(Ay38910Chip chip, int dataPort, int register, int value) {
        write(chip, SPECTRUM_SELECT, register);
        write(chip, dataPort, value);
    }

    private static void write(Ay38910Chip chip, int port, int value) {
        chip.write(port, (byte) value);
    }

    private static int read(Ay38910Chip chip, int port) {
        return chip.read(port) & 0xFF;
    }

    private static Ay38910Chip silentChip() {
        return chipWithSink(AudioSink.NULL);
    }

    private static Ay38910Chip chipWithSink(AudioSink sink) {
        return createChip(sink, PortWiring.SPECTRUM, Ay38910Chip.NO_INPUT);
    }

    private static Ay38910Chip createChip(AudioSink sink, PortWiring wiring, int ioPortAInput) {
        return new Ay38910Chip(sink, () -> CPU_CLOCK_HZ, wiring, ioPortAInput);
    }

    private static boolean hasPositive(short[] samples) {
        for (short sample : samples) {
            if (sample > 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasNegative(short[] samples) {
        for (short sample : samples) {
            if (sample < 0) {
                return true;
            }
        }
        return false;
    }

    private static short[] leftChannel(short[] interleavedSamples) {
        short[] output = new short[interleavedSamples.length / 2];
        for (int i = 0; i < output.length; i++) {
            output[i] = interleavedSamples[i * 2];
        }
        return output;
    }

    private static int maxAbs(short[] samples, int fromInclusive, int toExclusive) {
        int result = 0;
        for (int i = fromInclusive; i < toExclusive; i++) {
            result = Math.max(result, Math.abs(samples[i]));
        }
        return result;
    }

    @Test
    public void testSinclairReadsTheMaskedRegisterThroughTheSelectPortOnly() {
        Ay38910Chip chip = silentChip();
        write(chip, SPECTRUM_SELECT, 1);

        write(chip, SPECTRUM_DATA, 0xFF);

        assertEquals(0x0F, read(chip, SPECTRUM_SELECT));
        assertEquals(0xFF, read(chip, SPECTRUM_DATA));
    }

    @Test
    public void testDisconnectedSinclairSerialPortReadsExternalLevelsAndOutputLatch() {
        Ay38910Chip chip = createChip(AudioSink.NULL, PortWiring.SPECTRUM, 0xBF);
        write(chip, SPECTRUM_SELECT, 14);
        write(chip, SPECTRUM_DATA, 0x56);
        assertEquals(0xBF, read(chip, SPECTRUM_SELECT));
        write(chip, SPECTRUM_SELECT, 7);
        write(chip, SPECTRUM_DATA, 0x40);
        write(chip, SPECTRUM_SELECT, 14);
        assertEquals(0x16, read(chip, SPECTRUM_SELECT));
        write(chip, SPECTRUM_SELECT, 15);
        assertEquals(0xFF, read(chip, SPECTRUM_SELECT));
    }

    @Test
    public void testRegisterSelectDataAndReadAliases() {
        Ay38910Chip chip = createChip(AudioSink.NULL, PortWiring.SPECTRUM, Ay38910Chip.NO_INPUT);
        int[] selectPorts = {0xFFFD, 0xFEFD, 0xDFFD, 0xC001};
        int[] dataPorts = {0xBFFD, 0xBEFD, 0x9FFD, 0x8001};
        for (int i = 0; i < selectPorts.length; i++) {
            int coarseTonePeriod = i + 1;
            // Start on register 0 so every select alias must actually switch registers.
            write(chip, SPECTRUM_SELECT, 0);

            write(chip, selectPorts[i], 1);
            write(chip, dataPorts[i], 0xF0 | coarseTonePeriod);
            write(chip, SPECTRUM_SELECT, 1);

            for (int selectPort : selectPorts) {
                assertEquals(String.format("Read via 0x%04X after write via 0x%04X", selectPort, dataPorts[i]),
                        coarseTonePeriod, read(chip, selectPort));
            }
            assertEquals(0xFF, read(chip, dataPorts[i]));
        }
    }

    @Test
    public void testAmstradReadsTheSelectedRegisterThroughBothPortAliases() {
        Ay38910Chip chip = createChip(AudioSink.NULL, PortWiring.AMSTRAD, Ay38910Chip.NO_INPUT);

        writeRegister(chip, 0, 0x72);

        assertEquals(0x72, read(chip, 0xC001));
        assertEquals(0x72, read(chip, 0x8001));
    }

    @Test
    public void testTimexIgnoresTheHighAddressByteAndReadsOnlyThroughItsDataPort() {
        Ay38910Chip chip = createChip(AudioSink.NULL, PortWiring.TIMEX, Ay38910Chip.NO_INPUT);

        write(chip, 0xABF5, 1);
        write(chip, 0xCDF6, 0x73);

        assertEquals(0x03, read(chip, 0xFFF6));
        assertEquals(0xFF, read(chip, 0xFFF5));
        assertFalse(PortWiring.TIMEX.isRead(0xFFF5));
    }

    @Test
    public void testNonAyPortsDoNotSelectOrWriteRegisters() {
        Ay38910Chip chip = silentChip();
        writeRegister(chip, 1, 3);
        writeRegister(chip, 0, 0x12);
        for (int port : new int[]{0x7FFD, 0x3FFD, 0xFFFE, 0xBFFE, 0xFFFF, 0xBFFF}) {
            write(chip, port, 1);
            write(chip, port, 0x56);

            assertEquals(0x12, read(chip, SPECTRUM_SELECT));
            assertEquals(0xFF, read(chip, port));
        }
        write(chip, SPECTRUM_SELECT, 1);
        assertEquals(3, read(chip, SPECTRUM_SELECT));
    }

    @Test
    public void testOutdDataPortAliasProducesAudio() {
        RecordingAudioSink sink = new RecordingAudioSink();
        Ay38910Chip chip = chipWithSink(sink);
        // OUTD decrements B before output, so BC=BFFD appears on the bus as BEFD.
        int blockOutputPort = 0xBEFD;
        writeRegister(chip, blockOutputPort, 0, 0x20);
        writeRegister(chip, blockOutputPort, 1, 0x00);
        writeRegister(chip, blockOutputPort, 7, 0x38);
        writeRegister(chip, blockOutputPort, 8, 0x0F);

        chip.passedCycles(100_000);
        chip.close();
        assertTrue(hasPositive(sink.toShortArray()));
        assertTrue(hasNegative(sink.toShortArray()));
    }

    @Test
    public void testToneGenerationProducesPositiveAndNegativeSamples() {
        RecordingAudioSink sink = new RecordingAudioSink();
        Ay38910Chip chip = chipWithSink(sink);

        writeRegister(chip, 0, 0x20);
        writeRegister(chip, 1, 0x00);
        writeRegister(chip, 7, 0b00111000);
        writeRegister(chip, 8, 0x0F);

        chip.passedCycles(100_000);
        chip.close();

        short[] samples = sink.toShortArray();
        assertTrue(hasPositive(samples));
        assertTrue(hasNegative(samples));
    }

    @Test
    public void testSampleRateMatchesConfiguredOutputRate() {
        RecordingAudioSink sink = new RecordingAudioSink();
        Ay38910Chip chip = chipWithSink(sink);

        writeRegister(chip, 0, 0x20);
        writeRegister(chip, 7, 0b00111000);
        writeRegister(chip, 8, 0x0F);

        chip.passedCycles(CPU_CLOCK_HZ); // exactly one second of CPU cycles
        chip.close();

        int frames = sink.toShortArray().length / Ay38910Chip.CHANNELS;
        int expected = Ay38910Chip.SAMPLE_RATE;
        assertTrue("Expected ~" + expected + " frames for one second but got " + frames,
                Math.abs(frames - expected) <= expected / 100);
    }

    @Test
    public void testEnvelopeModeChangesAmplitudeOverTime() {
        RecordingAudioSink sink = new RecordingAudioSink();
        Ay38910Chip chip = chipWithSink(sink);

        writeRegister(chip, 0, 0x10);
        writeRegister(chip, 1, 0x00);
        writeRegister(chip, 7, 0b00111000);
        writeRegister(chip, 8, 0x10);
        writeRegister(chip, 11, 0x00);
        writeRegister(chip, 12, 0x06);
        writeRegister(chip, 13, 0x0D);

        chip.passedCycles(CPU_CLOCK_HZ / 5);
        chip.close();

        short[] samples = leftChannel(sink.toShortArray());
        int firstPeak = maxAbs(samples, 0, Math.min(32, samples.length));
        int laterPeak = maxAbs(samples, Math.max(0, samples.length / 2), samples.length);

        assertTrue("Envelope should increase amplitude over time", laterPeak > firstPeak);
    }

    @Test
    public void testWaveformHasLastSamplesAtTheEnd() {
        Ay38910Chip chip = silentChip();

        writeRegister(chip, 0, 0x20);
        writeRegister(chip, 1, 0x00);
        writeRegister(chip, 7, 0b00111000);
        writeRegister(chip, 8, 0x0F);

        chip.passedCycles(50_000);

        short[] waveform = chip.getWaveform();
        assertEquals("Nothing was played before", 0, waveform[0]);
        assertTrue(waveform[waveform.length - 1] != 0);
        chip.setVolume(0);
        chip.passedCycles(1000);
        assertEquals(0, chip.getWaveform()[waveform.length - 1]);
    }
}
