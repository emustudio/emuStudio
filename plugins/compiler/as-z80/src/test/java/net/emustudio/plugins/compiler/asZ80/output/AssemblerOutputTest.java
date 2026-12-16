/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.output;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.io.FileLoader;
import net.emustudio.emulib.io.TapeListener;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static java.util.Optional.empty;
import static java.util.Optional.of;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class AssemblerOutputTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void binPadsBetweenPhysicalWritesWithoutLeadingPadding() throws Exception {
        ProgramImage image = new ProgramImage(false);
        image.add(0x8123, 0x100, (byte) 0xf3);
        image.add(0x8126, 0x103, (byte) 0x76);
        Path output = folder.getRoot().toPath().resolve("program.bin");

        writeProgram(output, image, PluginSettings.UNAVAILABLE);

        assertArrayEquals(new byte[]{(byte) 0xf3, 0, 0, 0x76}, Files.readAllBytes(output));
    }

    @Test
    public void standardTapeFilesEncodeTheSameSpectrumCodePackets() throws Exception {
        ProgramImage image = new ProgramImage(false);
        image.add(0x8123, 0x100, (byte) 0x80, (byte) 0x7f, (byte) 0);
        Path tap = folder.getRoot().toPath().resolve("Demo.tap");
        Path tzx = folder.getRoot().toPath().resolve("Demo.tzx");

        writeProgram(tap, image, PluginSettings.UNAVAILABLE);
        writeProgram(tzx, image, PluginSettings.UNAVAILABLE);

        assertArrayEquals(new byte[]{
                19, 0, 0, 3, 'D', 'e', 'm', 'o', ' ', ' ', ' ', ' ', ' ', ' ',
                3, 0, 0x23, (byte) 0x81, 0, (byte) 0x80, 1,
                5, 0, (byte) 0xff, (byte) 0x80, 0x7f, 0, 0
        }, Files.readAllBytes(tap));
        assertArrayEquals(new byte[]{
                'Z', 'X', 'T', 'a', 'p', 'e', '!', 0x1a, 1, 20,
                0x10, (byte) 0xe8, 3, 19, 0, 0, 3, 'D', 'e', 'm', 'o', ' ', ' ', ' ', ' ', ' ', ' ',
                3, 0, 0x23, (byte) 0x81, 0, (byte) 0x80, 1,
                0x10, (byte) 0xe8, 3, 5, 0, (byte) 0xff, (byte) 0x80, 0x7f, 0, 0
        }, Files.readAllBytes(tzx));
    }

    @Test
    public void customTzxKeepsTheStandardHeaderAndWritesTheRequestedPulses() throws Exception {
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getString("tapeName")).andReturn(of("Wide \u2603 name++"));
        expect(settings.getBoolean("tzxTurbo")).andReturn(of(true));
        expect(settings.getInt("tzxPilotPulse")).andReturn(of(100));
        expect(settings.getInt("tzxPilotPulses")).andReturn(of(200));
        expect(settings.getInt("tzxSync1Pulse")).andReturn(of(300));
        expect(settings.getInt("tzxSync2Pulse")).andReturn(of(400));
        expect(settings.getInt("tzxZeroPulse")).andReturn(of(500));
        expect(settings.getInt("tzxOnePulse")).andReturn(of(600));
        expect(settings.getInt("tzxPauseMs")).andReturn(of(700));
        expect(settings.getInt("tzxTonePulse")).andReturn(of(800));
        expect(settings.getInt("tzxTonePulses")).andReturn(of(900));
        replay(settings);
        ProgramImage image = new ProgramImage(false);
        image.add(0x8000, 0x8000, (byte) 0x3e, (byte) 0x40);
        Path tzx = folder.getRoot().toPath().resolve("custom.tzx");

        writeProgram(tzx, image, settings);
        List<String> playback = playbackEvents(tzx);

        assertArrayEquals(new byte[]{
                'Z', 'X', 'T', 'a', 'p', 'e', '!', 0x1a, 1, 20,
                0x10, (byte) 0xbc, 2, 19, 0,
                0, 3, 'W', 'i', 'd', 'e', ' ', '?', ' ', 'n', 'a', 'm',
                2, 0, 0, (byte) 0x80, 0, (byte) 0x80, 99,
                0x12, 0x20, 3, (byte) 0x84, 3,
                0x11, 100, 0, 0x2c, 1, (byte) 0x90, 1, (byte) 0xf4, 1, 0x58, 2, (byte) 200, 0,
                8, (byte) 0xbc, 2, 4, 0, 0, (byte) 0xff, 0x3e, 0x40, (byte) 0x81
        }, Files.readAllBytes(tzx));
        assertEquals(List.of("MEMORY BLOCK", "header:19", "pause:700", "pulses:900/800/800/800",
                "pulses:202/100/300/400", "data:500/600/8/[-1, 62, 64, -127]", "pause:700"), playback);
    }

    @Test
    public void customTzxCanOmitThePureToneBlock() throws Exception {
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getBoolean("tzxTurbo")).andReturn(of(true));
        expect(settings.getString("tapeName")).andReturn(empty());
        expect(settings.getInt(anyString())).andStubReturn(empty());
        replay(settings);
        ProgramImage image = new ProgramImage(false);
        image.add(0x8000, 0x8000, (byte) 0x3e, (byte) 0x40);
        Path output = folder.getRoot().toPath().resolve("without-tone.tzx");

        writeProgram(output, image, settings);

        byte[] tape = Files.readAllBytes(output);
        assertEquals(0x10, tape[10]);
        assertEquals(0x11, tape[34]);
        assertArrayEquals(new byte[]{(byte) 0xff, 0x3e, 0x40, (byte) 0x81},
                Arrays.copyOfRange(tape, tape.length - 4, tape.length));
        assertEquals(List.of("MEMORY BLOCK", "header:19", "pause:1000",
                "pulses:3225/2168/667/735", "data:855/1710/8/[-1, 62, 64, -127]", "pause:1000"),
                playbackEvents(output));
    }

    @Test
    public void sourceTapeBlocksUseTheStandardHeaderAndFlagDefaults() throws Exception {
        Path source = folder.getRoot().toPath().resolve("program.asm");
        Path tape = source.resolveSibling("defaults.tap");
        ProgramImage image = new ProgramImage(false);
        image.add(0x8123, 0x100, (byte) 0x12, (byte) 0x34);
        SourceCodePosition site = SourceCodePosition.of(1, 0, source.toString());
        List<SaveRequest> saves = List.of(
                new SaveRequest(site, SaveRequest.Kind.BASIC, "defaults.tap", "A", new int[]{0x8123, 2}),
                new SaveRequest(site, SaveRequest.Kind.CODE, "defaults.tap", "B", new int[]{0x8123, 2}),
                new SaveRequest(site, SaveRequest.Kind.NUMBERS, "defaults.tap", "C", new int[]{0x8123, 2}),
                new SaveRequest(site, SaveRequest.Kind.HEADLESS, "defaults.tap", null, new int[]{0x8123, 2}));

        AssemblerOutput.write(source, source.resolveSibling("program.hex"), image, PluginSettings.UNAVAILABLE,
                saves, Set.of(source));

        byte[] file = Files.readAllBytes(tape);
        assertArrayEquals(new byte[]{0, (byte) 0x80, 2, 0}, Arrays.copyOfRange(file, 16, 20));
        assertArrayEquals(new byte[]{0x23, (byte) 0x81, 0, (byte) 0x80}, Arrays.copyOfRange(file, 43, 47));
        assertArrayEquals(new byte[]{0, (byte) 0x81, 0, (byte) 0x80}, Arrays.copyOfRange(file, 70, 74));
        assertArrayEquals(new byte[]{4, 0, (byte) 0xff, 0x12, 0x34, (byte) 0xd9},
                Arrays.copyOfRange(file, 81, file.length));
    }

    @Test
    public void tapePacketLengthCannotOverflowItsField() throws Exception {
        ProgramImage image = new ProgramImage(false);
        image.add(0, 0, new byte[65534]);
        Path output = folder.getRoot().toPath().resolve("large.tap");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> writeProgram(output, image, PluginSettings.UNAVAILABLE));

        assertTrue(error.getMessage().contains("too large"));
        assertFalse(Files.exists(output));
    }

    private void writeProgram(Path output, ProgramImage image, PluginSettings settings) throws Exception {
        AssemblerOutput.write(output.resolveSibling("program.asm"), output, image, settings, List.of(), Set.of());
    }

    private List<String> playbackEvents(Path path) throws Exception {
        List<String> events = new ArrayList<>();
        FileLoader.load(path, FileLoader.Format.TZX, new TapeListener() {
            @Override
            public void onInfo(String type, String details) {
                events.add(type);
            }

            @Override
            public void onStandardData(byte[] packet) {
                events.add("header:" + packet.length);
            }

            @Override
            public void onPulses(int[] lengths) {
                int last = lengths.length - 1;
                events.add("pulses:" + lengths.length + "/" + lengths[0] + "/" + lengths[last - 1] + "/" + lengths[last]);
            }

            @Override
            public void onPureData(int zero, int one, int bits, byte[] payload) {
                events.add("data:" + zero + "/" + one + "/" + bits + "/" + Arrays.toString(payload));
            }

            @Override
            public void onDirectRecording(int tstatesPerSample, int usedBits, byte[] samples) {
                events.add("direct recording");
            }

            @Override
            public void onPause(int durationMs) {
                events.add("pause:" + durationMs);
            }

            @Override
            public void onSetSignalLevel(int level) {
                events.add("level:" + level);
            }
        });
        return events;
    }
}
