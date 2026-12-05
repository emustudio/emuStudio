/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcspeaker;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.emulib.plugin.Context;
import net.emustudio.plugins.device.pcspeaker.api.SpeakerContext;
import org.easymock.Capture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    private static final long PLUGIN_ID = 17;
    private static final int FRAMES_PER_BLOCK = 256;
    private static final int FULL_VOLUME_SAMPLE = 2600;

    private final ApplicationApi api = mock(ApplicationApi.class);
    private final ContextPool contexts = mock(ContextPool.class);
    private final PluginSettings settings = mock(PluginSettings.class);
    private final Capture<Context> registeredContext = newCapture();
    private final RecordingSink sink = new RecordingSink();

    @Before
    public void expectContextRegistration() {
        expect(api.getContextPool()).andReturn(contexts);
        contexts.register(eq(PLUGIN_ID), capture(registeredContext), eq(SpeakerContext.class));
    }

    @After
    public void verifyMocks() {
        verify(api, contexts, settings);
    }

    @Test
    public void registersSpeakerContextAndSupportsHeadlessAutomation() {
        expect(settings.getBoolean("enabled")).andReturn(Optional.empty());
        expect(api.getGUI()).andStubReturn(null);
        DeviceImpl device = createDevice(Optional.empty());

        device.initialize();
        assertTrue(device.isAutomationSupported());
        assertFalse(device.isGuiSupported());
        assertFalse(device.isShowSettingsSupported());
        device.showGUI(null);
        device.showSettings(null);
        device.advance(25_456, true, true);
        device.reset();
        device.destroy();
    }

    @Test
    public void skipsAudioInitializationWhenDisabledEvenWithGuiAvailable() {
        GUI gui = mock(GUI.class);
        expect(settings.getBoolean("enabled")).andReturn(Optional.of(false));
        expect(api.getGUI()).andReturn(gui).times(2);
        DeviceImpl device = createDevice(Optional.empty());

        device.initialize();

        assertTrue(device.isGuiSupported());
        assertTrue(device.isShowSettingsSupported());
        device.showGUI(null);
        device.destroy();
    }

    @Test
    public void rendersSignedLittleEndianSamplesAndSilenceForBothDisabledLevels() throws Exception {
        SpeakerContext speaker = createSpeakerWithSink(Optional.empty());
        assertEquals(Void.class, speaker.getReadType());
        assertEquals(SpeakerContext.Signal.class, speaker.getWriteType());
        speaker.setClockKhz(48); // One frame per input cycle.

        speaker.writeData(0, new SpeakerContext.Signal(64, true, true));
        speaker.advance(64, true, false);
        speaker.advance(64, false, true);
        speaker.advance(64, false, false);

        short[] expected = new short[FRAMES_PER_BLOCK];
        Arrays.fill(expected, 0, 64, (short) FULL_VOLUME_SAMPLE);
        Arrays.fill(expected, 64, 128, (short) -FULL_VOLUME_SAMPLE);
        assertEquals(1, sink.blocks.size());
        assertArrayEquals(expected, sink.blocks.get(0));
    }

    @Test
    public void completesFirstBlockAtTheDefaultClockBoundary() throws Exception {
        SpeakerContext speaker = createSpeakerWithSink(Optional.empty());

        // At 4.773 MHz, 256 frames at 48 kHz take exactly 25,456 cycles.
        speaker.advance(25_455, true, false);
        speaker.advance(0, true, true);
        assertTrue(sink.blocks.isEmpty());

        speaker.advance(1, true, true);

        short[] expected = constantBlock(-FULL_VOLUME_SAMPLE);
        expected[FRAMES_PER_BLOCK - 1] = FULL_VOLUME_SAMPLE;
        assertEquals(1, sink.blocks.size());
        assertArrayEquals(expected, sink.blocks.get(0));
    }

    @Test
    public void carriesFractionalFrameTimeAcrossInputChanges() throws Exception {
        SpeakerContext speaker = createSpeakerWithSink(Optional.empty());
        speaker.setClockKhz(72); // Three input cycles produce two frames.

        speaker.advance(1, true, false);
        speaker.advance(1, true, true);
        speaker.advance(1, true, false);
        speaker.advance(380, true, true);
        assertTrue(sink.blocks.isEmpty());

        speaker.advance(1, true, false);

        short[] expected = constantBlock(FULL_VOLUME_SAMPLE);
        expected[1] = -FULL_VOLUME_SAMPLE;
        expected[FRAMES_PER_BLOCK - 1] = -FULL_VOLUME_SAMPLE;
        assertEquals(1, sink.blocks.size());
        assertArrayEquals(expected, sink.blocks.get(0));
    }

    @Test
    public void submitsMultipleBlocksAndRetainsTrailingFramesInOrder() throws Exception {
        SpeakerContext speaker = createSpeakerWithSink(Optional.empty());
        speaker.setClockKhz(48);

        speaker.advance(2 * FRAMES_PER_BLOCK + 3, true, true);
        assertEquals(2, sink.blocks.size());
        speaker.advance(FRAMES_PER_BLOCK - 3, true, false);

        short[] last = constantBlock(-FULL_VOLUME_SAMPLE);
        Arrays.fill(last, 0, 3, (short) FULL_VOLUME_SAMPLE);
        assertEquals(3, sink.blocks.size());
        assertArrayEquals(constantBlock(FULL_VOLUME_SAMPLE), sink.blocks.get(0));
        assertArrayEquals(constantBlock(FULL_VOLUME_SAMPLE), sink.blocks.get(1));
        assertArrayEquals(last, sink.blocks.get(2));
    }

    @Test
    public void scalesBothPolaritiesByConfiguredVolume() throws Exception {
        SpeakerContext speaker = createSpeakerWithSink(Optional.of(37));
        speaker.setClockKhz(48);

        speaker.advance(128, true, true);
        speaker.advance(128, true, false);

        short[] expected = constantBlock(962);
        Arrays.fill(expected, 128, FRAMES_PER_BLOCK, (short) -962);
        assertEquals(1, sink.blocks.size());
        assertArrayEquals(expected, sink.blocks.get(0));
    }

    @Test
    public void clampsNegativeVolumeToSilence() throws Exception {
        assertOutputAtVolume(-10, 0);
    }

    @Test
    public void clampsExcessVolumeToFullVolume() throws Exception {
        assertOutputAtVolume(150, FULL_VOLUME_SAMPLE);
    }

    @Test
    public void resetFlushesAudioAndDiscardsPartialBlockAndFractionalFrame() throws Exception {
        DeviceImpl device = createSpeakerWithSink(Optional.empty());
        device.setClockKhz(72);
        // One complete block, two pending frames, and two thirds of a frame.
        device.advance(388, true, true);
        assertEquals(1, sink.blocks.size());

        device.reset();

        assertEquals(1, sink.flushes);
        device.advance(383, true, false);
        assertEquals(1, sink.blocks.size());
        device.advance(1, true, false);
        assertEquals(2, sink.blocks.size());
        assertArrayEquals(constantBlock(-FULL_VOLUME_SAMPLE), sink.blocks.get(1));
    }

    @Test
    public void destroyClosesOutputOnceAndStopsSendingAudio() throws Exception {
        DeviceImpl device = createSpeakerWithSink(Optional.empty());
        device.setClockKhz(48);
        device.advance(FRAMES_PER_BLOCK, true, true);
        assertEquals(1, sink.blocks.size());

        device.destroy();
        device.advance(FRAMES_PER_BLOCK, true, false);
        device.reset();
        device.destroy();

        assertEquals(1, sink.closes);
        assertEquals(0, sink.flushes);
        assertEquals(1, sink.blocks.size());
    }

    private void assertOutputAtVolume(int volume, int sample) throws Exception {
        SpeakerContext speaker = createSpeakerWithSink(Optional.of(volume));
        speaker.setClockKhz(48);
        speaker.advance(FRAMES_PER_BLOCK, true, true);

        assertEquals(1, sink.blocks.size());
        assertArrayEquals(constantBlock(sample), sink.blocks.get(0));
    }

    private DeviceImpl createDevice(Optional<Integer> volume) {
        expect(settings.getInt("volumePercent")).andReturn(volume);
        replay(api, contexts, settings);
        DeviceImpl device = new DeviceImpl(PLUGIN_ID, api, settings);
        assertSame(device, registeredContext.getValue());
        return device;
    }

    private DeviceImpl createSpeakerWithSink(Optional<Integer> volume) throws ReflectiveOperationException {
        DeviceImpl device = createDevice(volume);
        // Replace the Java Sound output at the sink boundary for deterministic PCM assertions.
        Field audioSink = DeviceImpl.class.getDeclaredField("sink");
        audioSink.setAccessible(true);
        audioSink.set(device, sink);
        return device;
    }

    private static short[] constantBlock(int sample) {
        short[] block = new short[FRAMES_PER_BLOCK];
        Arrays.fill(block, (short) sample);
        return block;
    }

    private static final class RecordingSink implements AudioSink {
        private final List<short[]> blocks = new ArrayList<>();
        private int flushes;
        private int closes;

        @Override
        public void accept(byte[] pcmSamples, int length) {
            assertEquals(FRAMES_PER_BLOCK * Short.BYTES, length);
            short[] samples = new short[FRAMES_PER_BLOCK];
            ByteBuffer.wrap(pcmSamples, 0, length).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
            blocks.add(samples);
        }

        @Override
        public void flushAudio() {
            flushes++;
        }

        @Override
        public void close() {
            closes++;
        }
    }
}
