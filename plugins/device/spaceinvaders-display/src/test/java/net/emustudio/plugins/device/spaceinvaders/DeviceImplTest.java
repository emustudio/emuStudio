/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.spaceinvaders;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import org.easymock.Capture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class DeviceImplTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final byte[] memory = new byte[0x10000];
    private final Map<Integer, DeviceContext<Byte>> ports = new HashMap<>();
    private final List<Integer> interrupts = new ArrayList<>();
    private final Capture<PassedCyclesListener> cycles = newCapture();
    private int usedPort = -1;

    @Test
    public void testInterruptsFollowTheMonitor() throws Exception {
        DeviceImpl device = createDevice(Map.of());
        device.initialize();
        passCycles(12287);
        assertEquals(List.of(), interrupts);
        passCycles(1);
        assertEquals(List.of(0xCF), interrupts);
        passCycles(28672 - 12288);
        assertEquals(List.of(0xCF, 0xD7), interrupts);
        passCycles(33536 - 28672 + 12287);
        assertEquals(2, interrupts.size());
        passCycles(1);
        assertEquals(List.of(0xCF, 0xD7, 0xCF), interrupts);
        device.destroy();
    }

    @Test
    public void testPictureIsTurnedAndColored() throws Exception {
        Path file = file("screen.png");
        memory[0x2400] = 0x01; // left bottom corner
        memory[0x3FFF] = (byte) 0x80; // right top corner
        memory[0x2400 + 32 + 16] = 0x02; // x = 1, y = 255 - 129
        runAndDestroy(Map.of("screen_file", file));
        BufferedImage image = ImageIO.read(file.toFile());
        assertEquals(224, image.getWidth());
        assertEquals(256, image.getHeight());
        assertEquals(0xFF50FF50, image.getRGB(0, 255));
        assertEquals(0xFFFF5050, image.getRGB(223, 0));
        assertEquals(0xFFFFFFFF, image.getRGB(1, 126));
        assertEquals(0xFF000000, image.getRGB(1, 127));

        runAndDestroy(Map.of("screen_file", file, "color_overlay", false));
        assertEquals(0xFFFFFFFF, ImageIO.read(file.toFile()).getRGB(0, 255));
    }

    @Test
    public void testUsedPortIsReportedAndOthersAreFreed() {
        usedPort = 4;
        DeviceImpl device = createDevice(Map.of());
        String message = assertThrows(PluginInitializationException.class, device::initialize).getMessage();
        assertTrue(message, message.contains("port 4"));
        assertTrue(ports.isEmpty());
    }

    @Test
    public void testControlsAreHeldInAutomation() throws Exception {
        Path file = file("input.txt");
        Files.write(file, List.of("COIN", "", " LEFT "));
        DeviceImpl device = createDevice(Map.of("input_file", file));
        device.initialize();
        device.reset();
        assertEquals(Set.of(1, 2, 3, 4, 5), ports.keySet());
        assertEquals(0x08 | 0x01 | 0x20, ports.get(1).read(1).intValue());
        device.destroy();
        assertTrue(ports.isEmpty());

        Files.write(file, List.of("JUMP"));
        String message = assertThrows(PluginInitializationException.class,
                createDevice(Map.of("input_file", file))::initialize).getMessage();
        assertTrue(message, message.startsWith("input_file"));
    }

    @Test
    public void testSoundIsWrittenToFile() throws Exception {
        Path samples = folder.newFolder("samples").toPath();
        writeSample(samples.resolve("1.WAV"), 11_025);
        Files.write(samples.resolve("2.wav"), new byte[]{1, 2, 3});
        Path file = file("sound.wav");
        DeviceImpl device = createDevice(Map.of("audio_file", file, "sound_samples_directory", samples));
        device.initialize();
        ports.get(3).write(3, (byte) 0x22);
        passCycles(1_996_800);
        device.destroy();

        byte[] data;
        try (AudioInputStream input = AudioSystem.getAudioInputStream(file.toFile())) {
            data = input.readAllBytes();
        }
        assertEquals("One second", 48_000 * 4, data.length, 8);
        int firstQuarter = level(data, 6_000);
        assertEquals("The default volume is 25 %", 64 * 256 / 4, firstQuarter, 100);
        assertEquals(firstQuarter, level(data, 18_000), 10);
        assertEquals("The sample takes half a second", 0, level(data, 30_000));
    }

    @Test
    public void testSoundIsTurnedOffBySetting() throws Exception {
        Path samples = folder.newFolder("samples").toPath();
        writeSample(samples.resolve("1.wav"), 11_025);
        Path file = file("sound.wav");
        DeviceImpl device = createDevice(
                Map.of("audio_file", file, "sound_samples_directory", samples, "sound_enabled", false));
        device.initialize();
        ports.get(3).write(3, (byte) 0x02);
        passCycles(1_996_800);
        device.destroy();

        try (AudioInputStream input = AudioSystem.getAudioInputStream(file.toFile())) {
            assertEquals(0, level(input.readAllBytes(), 6_000));
        }
    }

    private static int level(byte[] data, int frame) {
        return data[frame * 4] & 0xFF | data[frame * 4 + 1] << 8;
    }

    private static void writeSample(Path file, int rate) throws IOException {
        byte[] data = new byte[rate / 2];
        Arrays.fill(data, (byte) (128 + 64));
        AudioFormat format = new AudioFormat(rate, 8, 1, false, false);
        AudioInputStream input = new AudioInputStream(new ByteArrayInputStream(data), format, data.length);
        AudioSystem.write(input, AudioFileFormat.Type.WAVE, file.toFile());
    }

    private Path file(String name) {
        return folder.getRoot().toPath().resolve(name);
    }

    private void passCycles(long count) {
        cycles.getValue().passedCycles(count);
    }

    private void runAndDestroy(Map<String, Object> settings) throws PluginInitializationException {
        DeviceImpl device = createDevice(settings);
        device.initialize();
        device.destroy();
    }

    @SuppressWarnings("unchecked")
    private static <T> Optional<T> find(Map<String, Object> values) {
        return Optional.ofNullable((T) values.get((String) getCurrentArgument(0)));
    }

    @SuppressWarnings("unchecked")
    private DeviceImpl createDevice(Map<String, Object> values) {
        PluginSettings settings = createMock(PluginSettings.class);
        expect(settings.getBoolean(anyString())).andAnswer(() -> find(values)).anyTimes();
        expect(settings.getPath(anyString())).andAnswer(() -> find(values)).anyTimes();

        Context8080 cpu = createNiceMock(Context8080.class);
        expect(cpu.attachDevice(anyInt(), anyObject())).andAnswer(() -> {
            int port = getCurrentArgument(0);
            if (port == usedPort) {
                return false;
            }
            ports.put(port, getCurrentArgument(1));
            return true;
        }).anyTimes();
        cpu.detachDevice(anyInt());
        expectLastCall().andAnswer(() -> ports.remove((Integer) getCurrentArgument(0))).anyTimes();
        cpu.signalInterrupt(anyObject());
        expectLastCall().andAnswer(() -> interrupts.add(((byte[]) getCurrentArgument(0))[0] & 0xFF)).anyTimes();
        cpu.addPassedCyclesListener(capture(cycles));
        expectLastCall().anyTimes();
        expect(cpu.getTargetFrequencyKHz()).andReturn(1996.8).anyTimes();

        MemoryContext<Byte> memoryContext = createNiceMock(MemoryContext.class);
        expect(memoryContext.getCellType()).andReturn(Byte.class).anyTimes();
        expect(memoryContext.peek(anyInt())).andAnswer(() -> memory[(int) getCurrentArgument(0)]).anyTimes();

        ContextPool contextPool = createNiceMock(ContextPool.class);
        try {
            expect(contextPool.getOrThrow(Context8080.class)).andReturn(cpu).anyTimes();
            expect(contextPool.getOrThrow(MemoryContext.class)).andReturn(memoryContext).anyTimes();
        } catch (PluginInitializationException e) {
            throw new AssertionError(e);
        }
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(contextPool).anyTimes();
        expect(applicationApi.getRunMode()).andReturn(RunMode.CLI_AUTO).anyTimes();
        replay(settings, cpu, memoryContext, contextPool, applicationApi);
        return new DeviceImpl(1, applicationApi, settings);
    }
}
