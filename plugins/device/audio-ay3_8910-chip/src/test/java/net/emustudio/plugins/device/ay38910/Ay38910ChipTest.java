/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.plugins.device.ay38910.audio.RecordingAudioSink;
import org.junit.Test;

import static net.emustudio.plugins.device.ay38910.AyPortWiring.SPECTRUM_DATA;
import static net.emustudio.plugins.device.ay38910.AyPortWiring.SPECTRUM_SELECT;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class Ay38910ChipTest {
    private static final int CPU_CLOCK_KHZ = 3_500;
    private static final int CPU_CLOCK_HZ = CPU_CLOCK_KHZ * 1000;

    @Test
    public void testWiringNormalizesMixedHexadecimalInput() {
        String selectPort = "1234";
        String dataPort = "0XFFFF";
        String readbackPorts = " 12ab, 0x0000 ";
        String mask = "FFFF";

        AyPortWiring wiring = AyPortWiring.parse(selectPort, dataPort, readbackPorts, mask);

        assertEquals("0x1234", wiring.selectText());
        assertEquals("0xFFFF", wiring.dataText());
        assertEquals("0x12AB, 0x0000", wiring.readbackText());
    }

    @Test
    public void testWiringReportsWhichFieldContainsAnAddressAboveSixteenBits() {
        String outOfRangeReadback = "10000";

        AyPortWiring.InvalidWiringException error = assertThrows(AyPortWiring.InvalidWiringException.class,
                () -> AyPortWiring.parse("FFFD", "BFFD", outOfRangeReadback, "C002"));

        assertEquals(AyPortWiring.Field.READBACK_PORTS, error.field);
    }

    @Test
    public void testSavingWiringRejectsAMaskThatMakesBothWritePortsMatch() {
        String lowByteOnlyMask = "00FF";
        AyPortWiring wiring = AyPortWiring.parse("FFFD", "BFFD", "FFFD", lowByteOnlyMask);

        AyPortWiring.InvalidWiringException error = assertThrows(AyPortWiring.InvalidWiringException.class,
                () -> wiring.save(PluginSettings.UNAVAILABLE));

        assertEquals(AyPortWiring.Field.ADDRESS_MASK, error.field);
    }

    @Test
    public void testSinclairReadsTheMaskedRegisterThroughTheSelectPortOnly() {
        Ay38910Chip chip = silentChip();
        chip.writeData(SPECTRUM_SELECT, 1);

        chip.writeData(SPECTRUM_DATA, 0xFF);

        assertEquals(0x0F, chip.readData(SPECTRUM_SELECT).intValue() & 0xFF);
        assertEquals(0xFF, chip.readData(SPECTRUM_DATA).intValue() & 0xFF);
    }

    @Test
    public void disconnectedSinclairSerialPortReadsExternalLevelsAndOutputLatch() {
        Ay38910Chip chip = new Ay38910Chip(AudioSink.NULL, Ay38910Chip.DEFAULT_SAMPLE_RATE,
                () -> CPU_CLOCK_KHZ, AyPortWiring.Preset.SINCLAIR.wiring, 0xBF);
        chip.writeData(SPECTRUM_SELECT, 14);
        chip.writeData(SPECTRUM_DATA, 0x56);
        assertEquals(0xBF, chip.readData(SPECTRUM_SELECT).intValue());
        chip.writeData(SPECTRUM_SELECT, 7);
        chip.writeData(SPECTRUM_DATA, 0x40);
        chip.writeData(SPECTRUM_SELECT, 14);
        assertEquals(0x16, chip.readData(SPECTRUM_SELECT).intValue());
        chip.writeData(SPECTRUM_SELECT, 15);
        assertEquals(0xFF, chip.readData(SPECTRUM_SELECT).intValue());
    }

    @Test
    public void testRegisterSelectDataAndReadAliases() {
        Ay38910Chip chip = new Ay38910Chip(AudioSink.NULL, Ay38910Chip.DEFAULT_SAMPLE_RATE,
                () -> CPU_CLOCK_KHZ, AyPortWiring.Preset.SINCLAIR.wiring);
        int[] selectPorts = {0xFFFD, 0xFEFD, 0xDFFD, 0xC001};
        int[] dataPorts = {0xBFFD, 0xBEFD, 0x9FFD, 0x8001};
        for (int i = 0; i < selectPorts.length; i++) {
            int coarseTonePeriod = i + 1;
            // Start on register 0 so every select alias must actually switch registers.
            chip.writeData(SPECTRUM_SELECT, 0);

            chip.writeData(selectPorts[i], 1);
            chip.writeData(dataPorts[i], ((0xF0 | coarseTonePeriod)) & 0xFF);
            chip.writeData(SPECTRUM_SELECT, 1);

            for (int selectPort : selectPorts) {
                assertEquals(String.format("Read via 0x%04X after write via 0x%04X", selectPort, dataPorts[i]),
                        coarseTonePeriod, chip.readData(selectPort).intValue() & 0xFF);
            }
            assertEquals(0xFF, chip.readData(dataPorts[i]).intValue() & 0xFF);
        }
    }

    @Test
    public void testDefaultWiringUsesSinclairAliases() {
        AyPortWiring wiring = AyPortWiring.load(PluginSettings.UNAVAILABLE);

        assertTrue(wiring.readsRegister(0xC001));
        assertTrue(wiring.acceptsWrite(0x8001));
        assertFalse(wiring.readsRegister(0x8001));
        assertFalse(wiring.readsRegister(0x3FFD));
    }

    @Test
    public void testAmstradReadsTheSelectedRegisterThroughBothPortAliases() {
        Ay38910Chip chip = new Ay38910Chip(AudioSink.NULL, Ay38910Chip.DEFAULT_SAMPLE_RATE,
                () -> CPU_CLOCK_KHZ, AyPortWiring.Preset.AMSTRAD.wiring);

        writeRegister(chip, 0, 0x72);

        assertEquals(0x72, chip.readData(0xC001).intValue() & 0xFF);
        assertEquals(0x72, chip.readData(0x8001).intValue() & 0xFF);
    }

    @Test
    public void testTimexIgnoresTheHighAddressByteAndReadsOnlyThroughItsDataPort() {
        Ay38910Chip chip = new Ay38910Chip(AudioSink.NULL, Ay38910Chip.DEFAULT_SAMPLE_RATE,
                () -> CPU_CLOCK_KHZ, AyPortWiring.Preset.TIMEX.wiring);

        chip.writeData(0xABF5, 1);
        chip.writeData(0xCDF6, 0x73);

        assertEquals(0x03, chip.readData(0xFFF6).intValue() & 0xFF);
        assertEquals(0xFF, chip.readData(0xFFF5).intValue() & 0xFF);
        assertFalse(AyPortWiring.Preset.TIMEX.wiring.readsRegister(0xFFF5));
    }

    @Test
    public void testNonAyPortsDoNotSelectOrWriteRegisters() {
        Ay38910Chip chip = silentChip();
        writeRegister(chip, 1, 3);
        writeRegister(chip, 0, 0x12);
        for (int port : new int[]{0x7FFD, 0x3FFD, 0xFFFE, 0xBFFE, 0xFFFF, 0xBFFF}) {
            chip.writeData(port, 1);
            chip.writeData(port, 0x56);

            assertEquals(0x12, chip.readData(SPECTRUM_SELECT).intValue() & 0xFF);
            assertEquals(0xFF, chip.readData(port).intValue() & 0xFF);
        }
        chip.writeData(SPECTRUM_SELECT, 1);
        assertEquals(3, chip.readData(SPECTRUM_SELECT).intValue() & 0xFF);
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
        int expected = Ay38910Chip.DEFAULT_SAMPLE_RATE;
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
    public void testWaveformBufferTracksGeneratedSamplesAndVolumeIsClamped() {
        Ay38910Chip chip = silentChip();

        chip.setVolumePercent(150);
        assertEquals(100, chip.getVolumePercent());

        writeRegister(chip, 0, 0x20);
        writeRegister(chip, 1, 0x00);
        writeRegister(chip, 7, 0b00111000);
        writeRegister(chip, 8, 0x0F);

        chip.passedCycles(50_000);

        assertTrue(chip.copyRecentWaveform().length > 0);
    }

    private static void writeRegister(Ay38910Chip chip, int register, int value) {
        writeRegister(chip, SPECTRUM_DATA, register, value);
    }

    private static void writeRegister(Ay38910Chip chip, int dataPort, int register, int value) {
        chip.writeData(SPECTRUM_SELECT, (register) & 0xFF);
        chip.writeData(dataPort, (value) & 0xFF);
    }

    private static Ay38910Chip silentChip() {
        return chipWithSink(AudioSink.NULL);
    }

    private static Ay38910Chip chipWithSink(AudioSink sink) {
        return new Ay38910Chip(sink, Ay38910Chip.DEFAULT_SAMPLE_RATE, () -> CPU_CLOCK_KHZ,
                AyPortWiring.load(PluginSettings.UNAVAILABLE));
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
}
