/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import net.emustudio.emulib.plugin.debugger.NavLink;
import net.emustudio.emulib.plugin.debugger.PackedStep;
import net.emustudio.emulib.plugin.debugger.StepView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Session-owned catalog of instruction recordings. Recordings live in memory or in a {@link RecordingFile}.
 */
public final class InstructionRecording implements AutoCloseable {
    public static final int DEFAULT_LIMIT = 1_000;
    public static final long FIRST_PAGE = 0;
    public static final long LATEST_PAGE = -1;
    public static final int PAGE_SIZE = 250;
    private static final Logger LOGGER = LoggerFactory.getLogger(InstructionRecording.class);
    private final List<Recording> recordings = new ArrayList<>();
    private final boolean supported;
    private final Supplier<String> processor;
    private final IntSupplier addressSpaceSize;
    private long nextSequence, nextRecording;
    private Recording current;
    private boolean active, paused;

    InstructionRecording(boolean supported, Supplier<String> processor, IntSupplier addressSpaceSize) {
        this.supported = supported;
        this.processor = processor;
        this.addressSpaceSize = addressSpaceSize;
    }

    private static Page memoryPage(Recording recording, long start) {
        long first = recording.first;
        long end = recording.end();
        long anchor = start == LATEST_PAGE ? end - 1 : Math.min(start, end - 1);
        long boundary = Math.max(first, anchor) / PAGE_SIZE * PAGE_SIZE;
        start = Math.max(first, boundary);
        long pageEnd = Math.min(end, boundary + PAGE_SIZE);
        long previous = start > first ? Math.max(first, boundary - PAGE_SIZE) : -1;
        long next = pageEnd < end ? pageEnd : -1;
        long number = boundary / PAGE_SIZE - first / PAGE_SIZE + 1;
        return new Page(recording.copy(start, (int) (pageEnd - start)), start, previous, next, number);
    }

    /**
     * Resolves a recorded link using only retained passive presentation, without loading a plugin.
     */
    public static OptionalLong resolveEvent(List<Event> history, long ownerOrdinal, NavLink link) {
        for (int i = history.size() - 1; i >= 0; i--) {
            Event event = history.get(i);
            if (event.sequence >= ownerOrdinal) continue;
            PackedStep packed = event.view.packed();
            if (packed == null ? event.view.rows.stream().anyMatch(row -> row.tags.contains(link.tag)) : packed.hasWrite(link.tag))
                return OptionalLong.of(event.sequence);
        }
        return OptionalLong.empty();
    }

    public synchronized boolean isRecording() {
        return active && (current.file == null || current.file.error().isEmpty());
    }

    public synchronized boolean isPaused() {
        return paused;
    }

    synchronized void setPaused(boolean paused) {
        if (!isRecording()) throw new IllegalStateException("Start recording first");
        this.paused = paused;
    }

    synchronized boolean requiresFullCapture() {
        return isRecording() && !paused;
    }

    public synchronized List<Recording> recordings() {
        return List.copyOf(recordings);
    }

    public synchronized void rename(Recording recording, String name) {
        if (recordings.contains(recording) && !name.isBlank()) recording.name = name.strip();
    }

    public synchronized void delete(Recording recording) {
        if (!canDelete(recording)) return;
        recordings.remove(recording);
        if (recording == current) {
            stop();
            current = null;
        }
    }

    public synchronized boolean canDelete(Recording recording) {
        return !(recording == current && isRecording()) && (recording.file == null || recording.file.isFinished());
    }

    public Page page(Recording recording, long start) throws IOException {
        synchronized (this) {
            if (!recordings.contains(recording)) return new Page(List.of(), 0, -1, -1, 1);
            if (recording.file == null) return memoryPage(recording, start);
        }
        return recording.file.page(start);
    }

    public synchronized Recording prepare(Options options) {
        if (options.limit <= 0 || options.limit > 1_000_000)
            throw new IllegalArgumentException("Recording limit must be 1..1000000");
        return prepare(options, options.range, null);
    }

    public synchronized void prepare(Path path, AddressRange range) {
        prepare(null, range, Objects.requireNonNull(path));
    }

    private Recording prepare(Options options, AddressRange range, Path destination) {
        requireSupported();
        if (range != null && (range.from < 0 || range.through < range.from || range.through >= addressSpaceSize.getAsInt()))
            throw new IllegalArgumentException("Recording range must be within CPU addresses, with From ≤ To");
        Recording recording = new Recording(++nextRecording, options, null, range);
        recording.pending = true;
        recording.destination = destination;
        recordings.add(recording);
        return recording;
    }

    synchronized void start(Options options) {
        begin(prepare(options));
    }

    synchronized void startPrepared(Recording recording) throws IOException {
        if (!recordings.contains(recording) || !recording.pending)
            throw new IllegalArgumentException("Select a recording that has not started");
        if (recording.destination != null) {
            recording.file = new RecordingFile(recording.destination, processor());
            recording.destination = null;
        }
        begin(recording);
    }

    private void begin(Recording recording) {
        stop();
        current = recording;
        recording.pending = false;
        active = true;
        paused = false;
    }

    synchronized void stop() {
        active = false;
        paused = false;
        if (current != null && current.file != null) current.file.finish();
    }

    public void open(Path path) throws IOException {
        RecordingFile file = new RecordingFile(path);
        synchronized (this) {
            Recording recording = new Recording(++nextRecording, null, file, null);
            recording.name = path.getFileName().toString();
            recordings.add(recording);
        }
    }

    public void save(Recording recording, Path path) throws IOException {
        RecordingFile file;
        List<Event> captured;
        synchronized (this) {
            if (!recordings.contains(recording) || recording.pending)
                throw new IOException("Select a recording that has started");
            file = recording.file;
            captured = file == null ? recording.copy(recording.first, recording.events.size()) : List.of();
        }
        if (file != null) file.save(path);
        else RecordingFile.write(path, processor(), captured);
    }

    synchronized void capture(boolean completed, Optional<StepView> view) {
        long sequence = ++nextSequence;
        if (view.isEmpty() || !isRecording() || paused) return;
        Event event = new Event(sequence, completed, view.get());
        AddressRange range = current.range;
        if (range != null) {
            int address = event.view.programLocation.orElse(-1);
            if (address < range.from || address > range.through) return;
        }
        if (current.file != null) {
            current.file.append(event);
            return;
        }
        current.append(event);
        if (current.options.mode == Mode.FIRST && current.events.size() == current.options.limit) {
            current.complete = true;
            stop();
        }
    }

    synchronized void fail(String message) {
        if (active && current.file != null) current.file.fail(message);
        stop();
        LOGGER.warn(message);
    }

    @Override
    public synchronized void close() {
        stop();
        for (Recording recording : recordings) {
            if (recording.file != null) recording.file.awaitFinished();
        }
    }

    private String processor() {
        requireSupported();
        return processor.get();
    }

    private void requireSupported() {
        if (!supported) throw new IllegalStateException("Instruction recording unsupported by this CPU");
    }

    public enum Mode {FIRST, LAST}

    public static final class AddressRange {
        public final int from, through;

        public AddressRange(int from, int through) {
            this.from = from;
            this.through = through;
        }
    }

    public static final class Options {
        public final Mode mode;
        public final int limit;
        public final AddressRange range;

        public Options(Mode mode, int limit, AddressRange range) {
            this.mode = Objects.requireNonNull(mode);
            this.limit = limit;
            this.range = range;
        }
    }

    /**
     * Swing holds a recording's identity and reads its events through pages.
     */
    public static final class Recording {
        private final long id;
        private final Options options;
        private final AddressRange range;
        private final List<Event> events = new ArrayList<>();
        private volatile String name = "Unnamed";
        private volatile RecordingFile file;
        private long first;
        private volatile boolean complete, pending;
        private Path destination;

        private Recording(long id, Options options, RecordingFile file, AddressRange range) {
            this.id = id;
            this.options = options;
            this.file = file;
            this.range = range;
        }

        public String name() {
            return name;
        }

        public Options options() {
            return options;
        }

        public AddressRange range() {
            return range;
        }

        public boolean isPending() {
            return pending;
        }

        public boolean isComplete() {
            return file == null ? complete : file.complete();
        }

        public boolean isFile() {
            return file != null;
        }

        public boolean isFileFinished() {
            return file != null && file.isFinished();
        }

        public String error() {
            return file == null ? "" : file.error();
        }

        @Override
        public String toString() {
            return id + " | " + name;
        }

        private long end() {
            return first + events.size();
        }

        private void append(Event event) {
            if (options.mode == Mode.LAST && events.size() == options.limit) {
                events.set((int) (first % events.size()), event);
                first++;
            } else {
                events.add(event);
            }
        }

        private List<Event> copy(long start, int count) {
            List<Event> result = new ArrayList<>(count);
            for (long i = start; i < start + count; i++) result.add(events.get((int) (i % events.size())));
            return Collections.unmodifiableList(result);
        }
    }

    public static final class Page {
        public final List<Event> events;
        public final long start, previous, next, number;

        Page(List<Event> events, long start, long previous, long next, long number) {
            this.events = events;
            this.start = start;
            this.previous = previous;
            this.next = next;
            this.number = number;
        }
    }

    public static final class Event {
        public final long sequence;
        public final boolean completed;
        public final StepView view;
        /**
         * Cached by {@link RecordingFile#sizeOf}.
         */
        volatile int encodedSize = -1;

        public Event(long sequence, boolean completed, StepView view) {
            if (sequence < 1) throw new IllegalArgumentException("Invalid recording sequence");
            this.sequence = sequence;
            this.completed = completed;
            this.view = Objects.requireNonNull(view);
        }
    }
}
