/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcspeaker;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Slider;
import net.emustudio.emulib.ui.Window;
import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.plugins.device.pcspeaker.api.SpeakerContext;
import org.easymock.Capture;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.IntConsumer;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    private static final long PLUGIN_ID = 17;
    private static final int FRAMES_PER_BLOCK = 256;
    private static final int FULL_VOLUME_SAMPLE = 2600;

    private final RecordingSink sink = new RecordingSink();

    private static short[] constantBlock(int sample) {
        short[] block = new short[FRAMES_PER_BLOCK];
        Arrays.fill(block, (short) sample);
        return block;
    }

    @Test
    public void registersSpeakerContextAndSupportsHeadlessAutomation() {
        DeviceImpl device = createDevice(null);

        device.initialize();
        assertTrue(device.isAutomationSupported());
        assertFalse(device.isGuiSupported());
        device.showGUI();
        device.advance(25_456, true, true);
        device.reset();
        device.destroy();
    }

    @Test
    public void volumeChangedInTheWindowTakesEffectAndIsSaved() {
        Capture<IntConsumer> onVolumeChange = newCapture();
        Slider slider = createMock(Slider.class);
        expect(slider.value(100)).andReturn(slider);
        expect(slider.onChange(capture(onVolumeChange))).andReturn(slider);
        Window window = createNiceMock(Window.class);
        expect(window.slider("Volume", 0, 100)).andReturn(slider);
        GUI gui = createMock(GUI.class);
        expect(gui.window(anyString())).andReturn(window);
        PluginSettings settings = createMock(PluginSettings.class);
        expect(settings.getInt("volume")).andReturn(Optional.empty());
        settings.set("volume", 50);
        replay(slider, window, gui, settings);

        DeviceImpl device = createDevice(settings, RunMode.GUI, gui);
        device.sink = sink;
        device.showGUI();
        onVolumeChange.getValue().accept(50);
        device.setClockKhz(48);
        device.advance(FRAMES_PER_BLOCK, true, true);

        verify(gui, settings);
        assertArrayEquals(constantBlock(FULL_VOLUME_SAMPLE / 2), sink.blocks.get(0));
    }

    @Test
    public void rendersSignedLittleEndianSamplesAndSilenceForBothDisabledLevels() {
        SpeakerContext speaker = createSpeaker(null);
        speaker.setClockKhz(48); // One frame per input cycle.

        speaker.write(0, new SpeakerContext.Signal(64, true, true));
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
    public void completesFirstBlockAtTheDefaultClockBoundary() {
        SpeakerContext speaker = createSpeaker(null);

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
    public void carriesFractionalFrameTimeAcrossInputChanges() {
        SpeakerContext speaker = createSpeaker(null);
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
    public void submitsMultipleBlocksAndRetainsTrailingFramesInOrder() {
        SpeakerContext speaker = createSpeaker(null);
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
    public void scalesBothPolaritiesByClampedConfiguredVolume() {
        int[][] volumeToSample = {{37, 962}, {-10, 0}, {150, FULL_VOLUME_SAMPLE}};
        for (int[] testCase : volumeToSample) {
            sink.blocks.clear();
            SpeakerContext speaker = createSpeaker(testCase[0]);
            speaker.setClockKhz(48);

            speaker.advance(128, true, true);
            speaker.advance(128, true, false);

            short[] expected = constantBlock(testCase[1]);
            Arrays.fill(expected, 128, FRAMES_PER_BLOCK, (short) -testCase[1]);
            assertEquals(1, sink.blocks.size());
            assertArrayEquals("volume " + testCase[0], expected, sink.blocks.get(0));
        }
    }

    @Test
    public void resetFlushesAudioAndDiscardsPartialBlockAndFractionalFrame() {
        DeviceImpl device = createSpeaker(null);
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
    public void destroyClosesOutputOnceAndStopsSendingAudio() {
        DeviceImpl device = createSpeaker(null);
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

    private DeviceImpl createDevice(PluginSettings settings, RunMode runMode, GUI gui) {
        ApplicationApi api = mock(ApplicationApi.class);
        ContextPool contexts = mock(ContextPool.class);
        Capture<SpeakerContext> registeredContext = newCapture();
        expect(api.getContextPool()).andReturn(contexts);
        expect(api.getRunMode()).andStubReturn(runMode);
        expect(api.getGUI()).andStubReturn(gui);
        contexts.register(eq(SpeakerContext.class), capture(registeredContext));
        replay(api, contexts);

        DeviceImpl device = new DeviceImpl(PLUGIN_ID, api, settings);

        verify(api, contexts);
        assertSame(device, registeredContext.getValue());
        return device;
    }

    private DeviceImpl createDevice(Integer volume) {
        PluginSettings settings = mock(PluginSettings.class);
        expect(settings.getInt("volume")).andReturn(Optional.ofNullable(volume));
        replay(settings);
        return createDevice(settings, RunMode.CLI_AUTO, null);
    }

    private DeviceImpl createSpeaker(Integer volume) {
        DeviceImpl device = createDevice(volume);
        device.sink = sink;
        return device;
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
