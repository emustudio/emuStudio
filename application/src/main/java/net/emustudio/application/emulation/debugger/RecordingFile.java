/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import net.emustudio.application.emulation.debugger.InstructionRecording.Event;
import net.emustudio.application.emulation.debugger.InstructionRecording.Page;
import net.emustudio.emulib.plugin.debugger.StepView;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;

import static net.emustudio.application.emulation.debugger.InstructionRecording.LATEST_PAGE;
import static net.emustudio.application.emulation.debugger.InstructionRecording.PAGE_SIZE;

/**
 * Versioned instruction recording file. A live file is written by a background thread that publishes page offsets
 * only after flushing their contents; an opened file is indexed once and then read one page at a time.
 */
final class RecordingFile {
    private static final int MAGIC = 0x454D5554, VERSION = 5;
    // Marker 1 held unpacked row events, which are no longer produced or read.
    private static final int END = 0, PACKED_EVENT = 2;
    // Frame header: marker, sequence and payload size.
    private static final int FRAME = 13;
    private static final int MAX_TEXT = 65536;
    private static final int MAX_EVENT_BYTES = 8 * 1024 * 1024;
    private static final int MAX_PAGE_BYTES = 16 * 1024 * 1024;
    private static final int QUEUE_EVENTS = 16_384;

    private final Path path;
    private final Writer writer;
    private final ArrayDeque<Event> queue = new ArrayDeque<>();
    private final List<Long> offsets = new ArrayList<>();
    private final CompletableFuture<Void> finished = new CompletableFuture<>();
    private long queuedBytes, publishedEnd;
    private int pageEvents;
    private long pageBytes;
    private boolean finishing;
    private volatile String error = "";

    /**
     * Creates a new file and starts its writer.
     */
    RecordingFile(Path path, String processor) throws IOException {
        this.path = path.toAbsolutePath().normalize();
        writer = new Writer(this.path, processor);
        publishedEnd = writer.position();
        Thread worker = new Thread(this::write, "instruction-recording-writer");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Opens an existing file; a truncated file keeps its readable prefix and reports why it is incomplete.
     */
    RecordingFile(Path path) throws IOException {
        this.path = path.toAbsolutePath().normalize();
        writer = null;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(this.path)))) {
            long position = readHeader(in);
            long count = 0, last = 0;
            while (true) {
                if (Thread.currentThread().isInterrupted())
                    throw new InterruptedIOException("Recording scan interrupted");
                Event event;
                try {
                    int marker = in.readUnsignedByte();
                    if (marker == END) {
                        if (in.readLong() != count || in.readLong() != last || in.read() != -1)
                            throw new IOException("Recording footer does not match its events");
                        break;
                    }
                    event = readFrame(in, marker);
                } catch (EOFException truncated) {
                    error = "Incomplete recording: missing footer or truncated instruction after " + count + " instructions";
                    break;
                }
                if (event.sequence <= last) throw new IOException("Invalid recording sequence");
                long bytes = FRAME + event.encodedSize;
                if (startsPage(bytes)) offsets.add(position);
                position += bytes;
                count++;
                last = event.sequence;
            }
            publishedEnd = position;
        }
        finishing = true;
        finished.complete(null);
    }

    /**
     * Writes a complete recording at once.
     */
    static void write(Path path, String processor, List<Event> events) throws IOException {
        try (Writer writer = new Writer(path, processor)) {
            for (Event event : events) writer.append(event);
        }
    }

    private static void requireProcessor(String processor) {
        if (processor.isBlank() || processor.length() > MAX_TEXT)
            throw new IllegalArgumentException("Invalid recording processor");
    }

    private static long readHeader(DataInput in) throws IOException {
        try {
            if (in.readInt() != MAGIC || in.readInt() != VERSION)
                throw new IOException("Unsupported instruction recording format/version");
            String processor = readText(in);
            requireProcessor(processor);
            return 12L + processor.getBytes(StandardCharsets.UTF_8).length;
        } catch (IOException | IllegalArgumentException e) {
            throw new IOException("Invalid or incomplete recording header", e);
        }
    }

    private static Event readFrame(DataInput in, int marker) throws IOException {
        if (marker != PACKED_EVENT) throw new IOException("Invalid or unsupported recording event marker");
        long sequence = in.readLong();
        byte[] encoded = new byte[readCount(in, MAX_EVENT_BYTES, "event bytes")];
        in.readFully(encoded);
        try (DataInputStream data = new DataInputStream(new ByteArrayInputStream(encoded))) {
            boolean completed = data.readBoolean();
            String summary = readText(data);
            Event event = new Event(sequence, completed, StepView.read(summary, readLocation(data), data));
            if (data.read() != -1) throw new IOException("Unexpected event data");
            event.encodedSize = encoded.length;
            return event;
        } catch (IllegalArgumentException failure) {
            throw new IOException("Invalid recorded presentation", failure);
        }
    }

    /**
     * Encoded presentation size; also validates the individual-record byte limit.
     */
    static int sizeOf(Event event) throws IOException {
        if (event.encodedSize >= 0) return event.encodedSize;
        StepView view = event.view;
        if (view.programLocation == null || view.programLocation.orElse(0) < 0)
            throw new IOException("Invalid program location");
        long size = 5L + textSize(view.summary) + view.encodedSize();
        if (size > MAX_EVENT_BYTES) throw new IOException("Recording event exceeds byte limit");
        event.encodedSize = (int) size;
        return event.encodedSize;
    }

    private static OptionalInt readLocation(DataInput in) throws IOException {
        int location = in.readInt();
        if (location < -1) throw new IOException("Invalid program location");
        return location < 0 ? OptionalInt.empty() : OptionalInt.of(location);
    }

    private static void writeText(ByteBuffer out, String text) {
        int start = out.position() + Integer.BYTES;
        byte[] bytes = out.array();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 128) {
                byte[] encoded = text.getBytes(StandardCharsets.UTF_8);
                out.putInt(encoded.length).put(encoded);
                return;
            }
            bytes[start + i] = (byte) c;
        }
        out.putInt(text.length());
        out.position(start + text.length());
    }

    private static String readText(DataInput in) throws IOException {
        byte[] encoded = new byte[readCount(in, MAX_TEXT * 4, "text bytes")];
        in.readFully(encoded);
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(encoded)).toString();
        if (text.length() > MAX_TEXT) throw new IOException("Recording text exceeds limit");
        return text;
    }

    private static int textSize(String text) throws IOException {
        if (text == null || text.length() > MAX_TEXT) throw new IOException("Invalid or oversized recording text");
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) >= 128) return 4 + text.getBytes(StandardCharsets.UTF_8).length;
        }
        return 4 + text.length();
    }

    private static int readCount(DataInput in, int maximum, String what) throws IOException {
        int count = in.readInt();
        if (count < 0 || count > maximum) throw new IOException("Invalid count of " + what);
        return count;
    }

    synchronized void append(Event event) {
        if (finishing) return;
        int size;
        try {
            size = sizeOf(event);
        } catch (IOException failure) {
            fail(failure.getMessage());
            return;
        }
        if (queue.size() >= QUEUE_EVENTS || queuedBytes + size > MAX_PAGE_BYTES) {
            fail("File writer fell behind");
            return;
        }
        if (queue.isEmpty()) notifyAll();
        queue.addLast(event);
        queuedBytes += size;
    }

    synchronized void finish() {
        finishing = true;
        notifyAll();
    }

    synchronized void fail(String message) {
        error = "Incomplete recording. " + message;
        finish();
    }

    String error() {
        return error;
    }

    boolean complete() {
        return isFinished() && error.isEmpty();
    }

    boolean isFinished() {
        return finished.isDone();
    }

    void awaitFinished() {
        finished.join();
    }

    void save(Path destination) throws IOException {
        if (!isFinished()) throw new IOException("Stop the recording before exporting it");
        Files.copy(path, destination);
    }

    Page page(long requested) throws IOException {
        long start, end;
        int index, pages;
        synchronized (this) {
            pages = offsets.size();
            if (pages == 0) return new Page(List.of(), 0, -1, -1, 1);
            index = requested == LATEST_PAGE ? pages - 1 : (int) Math.max(0, Math.min(requested, pages - 1));
            start = offsets.get(index);
            end = index + 1 < pages ? offsets.get(index + 1) : publishedEnd;
        }
        List<Event> events = new ArrayList<>(PAGE_SIZE);
        try (FileChannel channel = FileChannel.open(path)) {
            channel.position(start);
            DataInputStream in = new DataInputStream(new BufferedInputStream(Channels.newInputStream(channel)));
            while (start < end) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                Event event = readFrame(in, in.readUnsignedByte());
                events.add(event);
                start += FRAME + event.encodedSize;
            }
        }
        return new Page(List.copyOf(events), index, index > 0 ? index - 1 : -1,
                index + 1 < pages ? index + 1 : -1, index + 1L);
    }

    /**
     * Pages hold up to {@link InstructionRecording#PAGE_SIZE} events within a byte budget.
     */
    private boolean startsPage(long frameBytes) {
        boolean starts = pageEvents == 0 || pageEvents == PAGE_SIZE || pageBytes + frameBytes > MAX_PAGE_BYTES;
        if (starts) {
            pageEvents = 0;
            pageBytes = 0;
        }
        pageEvents++;
        pageBytes += frameBytes;
        return starts;
    }

    private void write() {
        List<Event> batch = new ArrayList<>(PAGE_SIZE);
        List<Long> newOffsets = new ArrayList<>();
        long lastFlush = System.nanoTime();
        try {
            while (take(batch, writer.position() > publishedEnd)) {
                for (Event event : batch) {
                    if (startsPage(FRAME + sizeOf(event))) newOffsets.add(writer.position());
                    writer.append(event);
                }
                if (System.nanoTime() - lastFlush >= 50_000_000L) {
                    publish(newOffsets);
                    lastFlush = System.nanoTime();
                }
                batch.clear();
            }
            publish(newOffsets);
            if (error.isEmpty()) writer.close();
            else writer.abort();
        } catch (IOException | RuntimeException | InterruptedException failure) {
            fail(failure.toString());
            try {
                writer.abort();
            } catch (IOException closing) {
                fail(failure + " (" + closing + ")");
            }
        } finally {
            synchronized (this) {
                queue.clear();
                queuedBytes = 0;
            }
            finished.complete(null);
        }
    }

    private synchronized boolean take(List<Event> batch, boolean unflushed) throws InterruptedException {
        if (unflushed && queue.isEmpty() && !finishing) wait(50);
        else while (queue.isEmpty() && !finishing) wait();
        while (!queue.isEmpty() && batch.size() < PAGE_SIZE) {
            Event event = queue.removeFirst();
            queuedBytes -= event.encodedSize;
            batch.add(event);
        }
        return !batch.isEmpty() || !finishing;
    }

    private void publish(List<Long> newOffsets) throws IOException {
        writer.flush();
        synchronized (this) {
            offsets.addAll(newOffsets);
            publishedEnd = writer.position();
        }
        newOffsets.clear();
    }

    static final class Writer implements AutoCloseable {
        private final DataOutputStream out;
        private ByteBuffer frame = ByteBuffer.allocate(4_096);
        private long count, lastSequence, position;
        private boolean closed, failed;

        Writer(Path path, String processor) throws IOException {
            this(create(path, processor), processor);
        }

        // Stream seam lets tests exercise failures without depending on a particular filesystem.
        Writer(OutputStream stream, String processor) throws IOException {
            out = new DataOutputStream(new BufferedOutputStream(stream, 65536));
            try {
                requireProcessor(processor);
                byte[] name = processor.getBytes(StandardCharsets.UTF_8);
                out.writeInt(MAGIC);
                out.writeInt(VERSION);
                out.writeInt(name.length);
                out.write(name);
                out.flush();
                position = 12L + name.length;
            } catch (IOException | RuntimeException e) {
                try {
                    out.close();
                } catch (IOException closing) {
                    e.addSuppressed(closing);
                }
                throw e;
            }
        }

        private static OutputStream create(Path path, String processor) throws IOException {
            requireProcessor(processor);
            return Files.newOutputStream(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        }

        void append(Event event) throws IOException {
            if (closed || failed) throw new IOException("Recording is closed or failed");
            try {
                if (event.sequence <= lastSequence) throw new IOException("Recording sequence is not increasing");
                int size = sizeOf(event);
                if (frame.capacity() < FRAME + size)
                    frame = ByteBuffer.allocate(Math.max(FRAME + size, frame.capacity() * 2));
                frame.clear();
                frame.put((byte) PACKED_EVENT).putLong(event.sequence).putInt(size);
                frame.put((byte) (event.completed ? 1 : 0));
                writeText(frame, event.view.summary);
                frame.putInt(event.view.programLocation.orElse(-1));
                event.view.write(frame);
                out.write(frame.array(), 0, frame.position());
                count++;
                lastSequence = event.sequence;
                position += FRAME + size;
            } catch (IOException | RuntimeException failure) {
                failed = true;
                if (failure instanceof IOException) throw (IOException) failure;
                throw new IOException("Invalid recording event", failure);
            }
        }

        long position() {
            return position;
        }

        void flush() throws IOException {
            out.flush();
        }

        @Override
        public void close() throws IOException {
            if (closed) return;
            closed = true;
            try (out) {
                if (!failed) {
                    out.writeByte(END);
                    out.writeLong(count);
                    out.writeLong(lastSequence);
                }
            }
        }

        /**
         * Keeps the readable prefix without claiming a failed capture is complete.
         */
        void abort() throws IOException {
            failed = true;
            close();
        }
    }
}
