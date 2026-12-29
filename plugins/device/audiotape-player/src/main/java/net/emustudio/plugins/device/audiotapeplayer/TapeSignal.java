/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer;

import net.emustudio.emulib.io.FileLoader;
import net.emustudio.emulib.io.TapeListener;
import net.jcip.annotations.Immutable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Signal recorded on a tape, as times when its level is set.
 * <p>
 * A standard block has a pilot tone (8063 pulses in a header, 3223 pulses in data; 2168 T-states each), two
 * synchronization pulses (667 and 735 T-states), and two pulses for each bit (855 T-states for 0, 1710 T-states for 1).
 *
 * @see <a href="https://worldofspectrum.org/faq/reference/48kreference.htm">ZX Spectrum 48K Technical Reference</a>
 * @see <a href="https://sinclair.wiki.zxnet.co.uk/wiki/Spectrum_tape_interface">Spectrum tape interface</a>
 */
@Immutable
final class TapeSignal {
    /**
     * Tape images give times in T-states of a 3.5 MHz CPU.
     */
    static final int TSTATES_PER_MS = 3500;
    static final int LEADING_PAUSE_MS = 2000;
    /**
     * Pause before a header in a TAP file, which does not store pauses. A program can work before it loads the next
     * file, e.g. some games draw an animated logo and need almost 4 seconds.
     */
    static final int TAP_HEADER_PAUSE_MS = 5000;
    /**
     * Pause before data in a TAP file. The ROM makes it when it saves a file.
     */
    static final int TAP_DATA_PAUSE_MS = 1000;

    private final long[] edges; // time * 2 + level
    private final long length;
    private final List<TapeEvent> events;

    private TapeSignal(Builder builder) {
        this.edges = Arrays.copyOf(builder.edges, builder.edgeCount);
        this.length = builder.time;
        this.events = List.copyOf(builder.events);
    }

    /**
     * Reads a tape image.
     *
     * @param path TAP or TZX file
     * @return signal
     * @throws IOException if the file cannot be read, or it is not a valid tape image
     */
    static TapeSignal load(Path path) throws IOException {
        FileLoader.Format format = FileLoader.Format.fromPath(path)
                .filter(FileLoader.Format::isTape)
                .orElseThrow(() -> new IOException("It is not a TAP or TZX file"));
        Builder builder = new Builder(format == FileLoader.Format.TAP);
        FileLoader.load(path, format, builder);
        return builder.build();
    }

    int getEdgeCount() {
        return edges.length;
    }

    long getTime(int edge) {
        return edges[edge] >>> 1;
    }

    /**
     * Returns the level of the signal from an edge on.
     *
     * @param edge index of the edge
     * @return 0 or 1
     */
    byte getLevel(int edge) {
        return (byte) (edges[edge] & 1);
    }

    /**
     * Returns the length of the whole tape.
     *
     * @return length in T-states, always positive
     */
    long getLength() {
        return length;
    }

    /**
     * Returns what is on the tape.
     *
     * @return events sorted by time
     */
    List<TapeEvent> getEvents() {
        return events;
    }

    /**
     * Makes the signal from blocks of a tape image. It begins with a pause.
     */
    static final class Builder implements TapeListener {
        private static final int PILOT_PULSE = 2168;
        private static final int PILOT_HEADER_PULSES = 8063;
        private static final int PILOT_DATA_PULSES = 3223;
        private static final int SYNC1_PULSE = 667;
        private static final int SYNC2_PULSE = 735;
        private static final int SYNC3_PULSE = 954;
        private static final int ZERO_PULSE = 855;
        private static final int ONE_PULSE = 1710;

        private final boolean addPauses;
        private final List<TapeEvent> events = new ArrayList<>();
        private long[] edges = new long[4096];
        private int edgeCount;
        private long time;
        private boolean high; // level of the next pulse
        private boolean lastPulseOpen; // the last pulse needs an edge at its end
        private boolean afterStandardData;

        /**
         * @param addPauses whether to add pauses between standard blocks; false if the tape image gives its own ones
         */
        Builder(boolean addPauses) {
            this.addPauses = addPauses;
            onPause(LEADING_PAUSE_MS);
        }

        TapeSignal build() {
            if (lastPulseOpen) {
                addEdge(high);
                time += TSTATES_PER_MS; // so that the program notices the edge before the line is released
                lastPulseOpen = false;
            }
            return new TapeSignal(this);
        }

        @Override
        public void onStandardData(byte[] packet) {
            int flag = packet[0] & 0xFF;
            boolean header = flag < 0x80;
            if (addPauses && afterStandardData) {
                onPause(header ? TAP_HEADER_PAUSE_MS : TAP_DATA_PAUSE_MS);
            }
            afterStandardData = true;
            int pilotPulses = header ? PILOT_HEADER_PULSES : PILOT_DATA_PULSES;
            addEvent(PILOT_PULSE, "PILOT", (header ? "header, " : "data, ") + pilotPulses + " pulses");
            for (int i = 0; i < pilotPulses; i++) {
                addPulse(PILOT_PULSE);
            }
            addEvent(SYNC1_PULSE, "SYNC1", "");
            addPulse(SYNC1_PULSE);
            addEvent(SYNC2_PULSE, "SYNC2", "");
            addPulse(SYNC2_PULSE);

            int last = packet.length - 1;
            addByteEvent("FLAG", flag);
            addByte(flag, ZERO_PULSE, ONE_PULSE, 8);
            if (last > 1) {
                addEvent(bitPulse(packet[1], ZERO_PULSE, ONE_PULSE), "DATA", formatLength(last - 1));
            }
            for (int i = 1; i < last; i++) {
                addByte(packet[i], ZERO_PULSE, ONE_PULSE, 8);
            }
            addByteEvent("CHECKSUM", packet[last]);
            addByte(packet[last], ZERO_PULSE, ONE_PULSE, 8);
            addEvent(SYNC3_PULSE, "SYNC3", "");
            addPulse(SYNC3_PULSE);
        }

        @Override
        public void onPulses(int[] pulseLengths) {
            if (pulseLengths.length > 0) {
                addEvent(pulseLengths[0], "PULSES", pulseLengths.length + " pulses");
            }
            for (int pulseLength : pulseLengths) {
                addPulse(pulseLength);
            }
        }

        @Override
        public void onPureData(int zeroBitPulseLen, int oneBitPulseLen, int usedBitsInLastByte, byte[] data) {
            if (data.length > 0) {
                addEvent(bitPulse(data[0], zeroBitPulseLen, oneBitPulseLen), "PURE DATA", formatLength(data.length));
            }
            for (int i = 0; i < data.length; i++) {
                int bits = (i == data.length - 1) ? usedBitsInLastByte : 8;
                addByte(data[i], zeroBitPulseLen, oneBitPulseLen, bits);
            }
        }

        @Override
        public void onDirectRecording(int tstatesPerSample, int usedBitsInLastByte, byte[] samples) {
            if (samples.length == 0) {
                return;
            }
            addEvent(tstatesPerSample, "DIRECT REC",
                    formatLength(samples.length) + ", " + tstatesPerSample + " T/sample");
            for (int i = 0; i < samples.length; i++) {
                int bits = (i == samples.length - 1) ? usedBitsInLastByte : 8;
                for (int bit = 0; bit < bits; bit++) {
                    boolean sample = (samples[i] & (0x80 >>> bit)) != 0;
                    if (sample != high || (i == 0 && bit == 0)) {
                        addEdge(sample);
                    }
                    high = sample;
                    time += tstatesPerSample;
                }
            }
            lastPulseOpen = false;
        }

        @Override
        public void onPause(int durationMs) {
            if (durationMs == 0) {
                onInfo("STOP TAPE", "Stop the tape (pause=0)");
                return;
            }
            int pause = durationMs * TSTATES_PER_MS;
            addEvent(pause, "PAUSE", durationMs + " ms");
            addPulse(pause);
            lastPulseOpen = false;
        }

        @Override
        public void onSetSignalLevel(int level) {
            high = level != 0;
            onInfo("SIGNAL", "level=" + level);
        }

        @Override
        public void onInfo(String type, String details) {
            addEvent(0, type, details);
        }

        private void addByte(int data, int zeroPulse, int onePulse, int bits) {
            for (int bit = 0; bit < bits; bit++) {
                int pulse = bitPulse(data << bit, zeroPulse, onePulse);
                addPulse(pulse);
                addPulse(pulse);
            }
        }

        private static int bitPulse(int data, int zeroPulse, int onePulse) {
            return ((data & 0x80) == 0) ? zeroPulse : onePulse;
        }

        private void addPulse(int pulseLength) {
            addEdge(high);
            time += pulseLength;
            high = !high;
            lastPulseOpen = true;
        }

        private void addEdge(boolean level) {
            if (edgeCount == edges.length) {
                edges = Arrays.copyOf(edges, edgeCount * 2);
            }
            edges[edgeCount++] = (time << 1) | (level ? 1 : 0);
        }

        private void addByteEvent(String type, int value) {
            addEvent(bitPulse(value, ZERO_PULSE, ONE_PULSE), type, String.format("0x%02X", value & 0xFF));
        }

        private void addEvent(int pulseLength, String type, String details) {
            events.add(new TapeEvent(time, pulseLength, type, details));
        }

        private static String formatLength(int bytes) {
            return String.format("length=0x%04X", bytes);
        }
    }
}
