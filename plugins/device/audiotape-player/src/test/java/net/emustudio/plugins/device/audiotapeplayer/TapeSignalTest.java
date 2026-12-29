/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class TapeSignalTest {
    private static final long START = 2000 * 3500; // pause at the beginning
    private static final long END = 3500; // the last edge is held for 1 ms

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final TapeSignal.Builder builder = new TapeSignal.Builder(false);

    @Test
    public void testDataBlock() throws Exception {
        TapeSignal signal = TapeSignal.load(TapeFiles.writeTap(path("data.tap"), 0xFF, 0x80));

        // pause, pilot, 2 x sync, 3 bytes, sync, closing edge
        assertEquals(1 + 3223 + 2 + 3 * 16 + 1 + 1, signal.getEdgeCount());
        int ones = 8 + 1 + 7; // 0xFF, 0x80, checksum 0x7F
        long closingEdge = START + 3223 * 2168 + 667 + 735 + 2L * (ones * 1710 + (24 - ones) * 855) + 954;
        assertEquals(closingEdge, signal.getTime(signal.getEdgeCount() - 1));
        assertEquals(closingEdge + END, signal.getLength());
        for (int edge = 0; edge < signal.getEdgeCount(); edge++) {
            assertEquals("Edge " + edge, edge % 2, signal.getLevel(edge));
        }
        assertEquals(
                List.of("PAUSE", "PILOT", "SYNC1", "SYNC2", "FLAG", "DATA", "CHECKSUM", "SYNC3"),
                signal.getEvents().stream().map(event -> event.type).collect(Collectors.toList()));
        assertEquals(START + 3223 * 2168, signal.getEvents().get(2).tstate);
    }

    @Test
    public void testPausesAreBetweenBlocksOfTap() throws Exception {
        Path data = TapeFiles.writeTap(path("data.tap"), 0xFF, 0x80);
        Path header = TapeFiles.writeTap(path("header.tap"), 0, 0x80);
        long dataLength = TapeSignal.load(data).getLength() - START - END;
        long headerLength = TapeSignal.load(header).getLength() - START - END;
        Path tape = path("tape.tap");
        Files.write(tape, Files.readAllBytes(data));
        Files.write(tape, Files.readAllBytes(header), StandardOpenOption.APPEND);
        Files.write(tape, Files.readAllBytes(data), StandardOpenOption.APPEND);

        TapeSignal signal = TapeSignal.load(tape);

        assertEquals(
                START + dataLength + 5000 * 3500 + headerLength + 1000 * 3500 + dataLength + END, signal.getLength());
        assertEquals(List.of("2000 ms", "5000 ms", "1000 ms"), signal.getEvents().stream()
                .filter(event -> event.type.equals("PAUSE")).map(event -> event.details).collect(Collectors.toList()));
    }

    @Test
    public void testHeaderHasLongerPilotTone() {
        builder.onStandardData(new byte[]{0, 0});
        assertEquals(1 + 8063 + 2 + 2 * 16 + 1 + 1, builder.build().getEdgeCount());
    }

    @Test
    public void testPureDataUseOnlySomeBitsOfLastByte() {
        builder.onPureData(10, 20, 3, new byte[]{0, (byte) 0b10111111});
        TapeSignal signal = builder.build();
        assertEquals(1 + 2 * (8 + 3) + 1, signal.getEdgeCount());
        assertEquals(START + 2 * (8 * 10 + 20 + 10 + 20) + END, signal.getLength());
    }

    @Test
    public void testDirectRecordingSetsLevelBySamples() {
        builder.onDirectRecording(100, 4, new byte[]{(byte) 0b00110001, (byte) 0b10010000});
        TapeSignal signal = builder.build();
        assertArrayEquals(
                new long[]{0, START, START + 200, START + 400, START + 700, START + 900, START + 1100},
                getTimes(signal));
        assertArrayEquals(new int[]{0, 0, 1, 0, 1, 0, 1}, getLevels(signal));
        assertEquals("There is no closing edge", START + 1200, signal.getLength());
    }

    @Test
    public void testSignalLevelAndPauses() {
        builder.onSetSignalLevel(0);
        builder.onPulses(new int[]{5, 6});
        builder.onPause(0);
        builder.onPause(1);
        TapeSignal signal = builder.build();
        assertArrayEquals(new long[]{0, START, START + 5, START + 11}, getTimes(signal));
        assertArrayEquals(new int[]{0, 0, 1, 0}, getLevels(signal));
        assertEquals(START + 11 + 3500, signal.getLength());
    }

    @Test
    public void testOtherFilesAreRefused() throws Exception {
        Path file = TapeFiles.writeTap(path("data.bin"), 0xFF);
        assertThrows(IOException.class, () -> TapeSignal.load(file));
        assertThrows(IOException.class, () -> TapeSignal.load(path("missing.tap")));
    }

    private Path path(String name) {
        return folder.getRoot().toPath().resolve(name);
    }

    private static long[] getTimes(TapeSignal signal) {
        long[] times = new long[signal.getEdgeCount()];
        Arrays.setAll(times, signal::getTime);
        return times;
    }

    private static int[] getLevels(TapeSignal signal) {
        int[] levels = new int[signal.getEdgeCount()];
        Arrays.setAll(levels, signal::getLevel);
        return levels;
    }
}
