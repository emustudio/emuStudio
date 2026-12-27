/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.recording;

import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.UnaryOperator;
import java.util.zip.CRC32;

/**
 * Pages in a file. The file starts with a header: the format, its version, the computer name and the registers. Frames
 * follow; each holds one page and its checksum.
 * <p>
 * A background thread writes the pages, so that the CPU does not wait for the disk. If the disk is too slow, the CPU
 * waits until there is space in the queue; no page is lost.
 */
@ThreadSafe
final class FilePageStore implements PageStore {
    static final String EXTENSION = "emutrace";
    static final int VERSION = 1;

    private static final Logger LOGGER = LoggerFactory.getLogger(FilePageStore.class);
    private static final byte[] MAGIC = "emuStudio recording\n".getBytes(StandardCharsets.US_ASCII);
    private static final int DEVELOP_MAGIC = 0x454D5554;
    private static final int FRAME_HEADER = 16;
    private static final int FRAME_TRAILER = 4;
    private static final int MAX_REGISTERS = 100_000;
    private static final int QUEUE_SIZE = 8;
    private static final EncodedPage END = new EncodedPage(0, 0, new byte[0]);

    private final FileChannel channel;
    private final Object lock = new Object();
    @GuardedBy("lock")
    private final List<Frame> frames;
    @GuardedBy("lock")
    private final List<EncodedPage> pending = new ArrayList<>();
    private final BlockingQueue<EncodedPage> queue = new ArrayBlockingQueue<>(QUEUE_SIZE);
    private final CompletableFuture<Void> written = new CompletableFuture<>();
    private final DataOutputStream output;
    private final long headerSize;
    private final AtomicBoolean finished = new AtomicBoolean();
    private volatile IOException failure;

    private FilePageStore(FileChannel channel, List<Frame> frames, DataOutputStream output, long headerSize) {
        this.channel = channel;
        this.frames = new ArrayList<>(frames);
        this.output = output;
        this.headerSize = headerSize;
        if (output == null) {
            written.complete(null);
        }
    }

    /**
     * Creates a file for a new recording.
     *
     * @param path    the file
     * @param header  header of the recording
     * @param wrapper wraps the output stream of the file
     * @return the store; pages can be added
     * @throws IOException if the file cannot be written
     */
    static FilePageStore create(Path path, RecordingHeader header, UnaryOperator<OutputStream> wrapper) throws IOException {
        DataOutputStream output = new DataOutputStream(new BufferedOutputStream(
                wrapper.apply(Files.newOutputStream(path)), 1 << 16
        ));
        try {
            byte[] encodedHeader = encodeHeader(header);
            output.write(encodedHeader);
            output.flush();
            FilePageStore store = new FilePageStore(
                    FileChannel.open(path, StandardOpenOption.READ), List.of(), output, encodedHeader.length
            );
            Thread writer = new Thread(store::writePages, "emuStudio recording writer");
            writer.setDaemon(true);
            writer.start();
            return store;
        } catch (IOException | RuntimeException e) {
            output.close();
            throw e;
        }
    }

    /**
     * Opens a recording. If the file is cut off, it is opened up to the last complete page.
     *
     * @param path the file
     * @return the store, its header, and a warning if the file is cut off
     * @throws IOException if the file cannot be read, or if it is not a recording which can be opened
     */
    static Opened open(Path path) throws IOException {
        FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
        try {
            RecordingHeader header = readHeader(new DataInputStream(new BufferedInputStream(Channels.newInputStream(channel))));
            long headerSize = encodeHeader(header).length;
            long position = headerSize;
            long size = channel.size();
            List<Frame> frames = new ArrayList<>();
            ByteBuffer buffer = ByteBuffer.allocate(FRAME_HEADER);
            long expected = -1;
            boolean cutOff = false;
            while (position < size) {
                if (size - position < FRAME_HEADER) {
                    cutOff = true;
                    break;
                }
                buffer.clear();
                readFully(channel, buffer, position);
                buffer.flip();
                int length = buffer.getInt();
                long firstIndex = buffer.getLong();
                int count = buffer.getInt();
                if (length < 0 || count < 1 || count > Recording.PAGE_SIZE || firstIndex < 0
                        || (expected >= 0 && firstIndex != expected)
                        || size - position - FRAME_HEADER < (long) length + FRAME_TRAILER) {
                    cutOff = true;
                    break;
                }
                frames.add(new Frame(position, length, firstIndex, count));
                position += FRAME_HEADER + length + FRAME_TRAILER;
                expected = firstIndex + count;
            }
            String warning = null;
            if (cutOff) {
                long steps = frames.stream().mapToLong(frame -> frame.count).sum();
                warning = String.format(Locale.ROOT, "The file is cut off; it shows the first %,d instructions.", steps);
            }
            return new Opened(header, new FilePageStore(channel, frames, null, headerSize), warning);
        } catch (IOException | RuntimeException e) {
            channel.close();
            throw e;
        }
    }

    /**
     * Writes a complete recording. A file which already exists is replaced only when the new one is written.
     *
     * @param path   the file
     * @param header header of the recording
     * @param pages  supplier of pages, in order
     * @param count  number of pages
     * @throws IOException if the file cannot be written
     */
    static void write(Path path, RecordingHeader header, PageSupplier pages, int count) throws IOException {
        Path absolute = path.toAbsolutePath();
        // Not Files.createTempFile: its owner-only permissions would stay on the saved file
        Path temporary = absolute.resolveSibling(
                "." + absolute.getFileName() + "." + Long.toHexString(System.nanoTime()) + ".tmp"
        );
        try {
            try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(
                    Files.newOutputStream(temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE), 1 << 16
            ))) {
                output.write(encodeHeader(header));
                for (int i = 0; i < count; i++) {
                    writeFrame(output, pages.get(i));
                }
            }
            try {
                Files.move(temporary, absolute, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, absolute, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    @Override
    public int size() {
        synchronized (lock) {
            return frames.size() + pending.size();
        }
    }

    @Override
    public long getFirstIndex(int page) {
        synchronized (lock) {
            return page < frames.size() ? frames.get(page).firstIndex : pending.get(page - frames.size()).getFirstIndex();
        }
    }

    @Override
    public int getCount(int page) {
        synchronized (lock) {
            return page < frames.size() ? frames.get(page).count : pending.get(page - frames.size()).getCount();
        }
    }

    @Override
    public EncodedPage read(int page) throws IOException {
        Frame frame;
        synchronized (lock) {
            if (page >= frames.size()) {
                return pending.get(page - frames.size());
            }
            frame = frames.get(page);
        }
        ByteBuffer buffer = ByteBuffer.allocate(frame.length + FRAME_TRAILER);
        readFully(channel, buffer, frame.position + FRAME_HEADER);
        buffer.flip();
        byte[] data = new byte[frame.length];
        buffer.get(data);
        if (buffer.getInt() != checksum(frame.firstIndex, frame.count, data)) {
            throw new IOException("Page " + (page + 1) + " of the recording is damaged");
        }
        return new EncodedPage(frame.firstIndex, frame.count, data);
    }

    @Override
    public void append(EncodedPage page) throws IOException {
        if (output == null) {
            throw new IllegalStateException("The recording is only for reading");
        }
        checkFailure();
        synchronized (lock) {
            pending.add(page);
        }
        offer(page);
    }

    @Override
    public CompletableFuture<Void> finish() {
        if (output != null && finished.compareAndSet(false, true)) {
            try {
                offer(END);
            } catch (IOException e) {
                return written;
            }
        }
        return written;
    }

    @Override
    public void removeFirst() {
        throw new UnsupportedOperationException("Pages of a file are kept");
    }

    @Override
    public void close() {
        if (output != null) {
            finish();
            try {
                written.get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                LOGGER.warn("The recording was not written completely", e);
            }
        }
        try {
            channel.close();
        } catch (IOException e) {
            LOGGER.warn("Could not close the recording", e);
        }
    }

    private void offer(EncodedPage page) throws IOException {
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    if (queue.offer(page, 100, TimeUnit.MILLISECONDS)) {
                        return;
                    }
                    checkFailure();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void checkFailure() throws IOException {
        IOException e = failure;
        if (e != null) {
            throw new IOException("The recording cannot be written: " + e.getMessage(), e);
        }
    }

    private void writePages() {
        long position = headerSize;
        try (DataOutputStream out = output) {
            while (true) {
                EncodedPage page = queue.take();
                if (page == END) {
                    break;
                }
                writeFrame(out, page);
                out.flush();
                synchronized (lock) {
                    pending.remove(0);
                    frames.add(new Frame(position, page.getData().length, page.getFirstIndex(), page.getCount()));
                }
                position += FRAME_HEADER + page.getData().length + FRAME_TRAILER;
            }
        } catch (IOException e) {
            failure = e;
            written.completeExceptionally(e);
            return;
        } catch (InterruptedException e) {
            failure = new InterruptedIOException("Writing was interrupted");
            written.completeExceptionally(failure);
            return;
        }
        written.complete(null);
    }

    private static void writeFrame(DataOutputStream output, EncodedPage page) throws IOException {
        byte[] data = page.getData();
        output.writeInt(data.length);
        output.writeLong(page.getFirstIndex());
        output.writeInt(page.getCount());
        output.write(data);
        output.writeInt(checksum(page.getFirstIndex(), page.getCount(), data));
    }

    private static int checksum(long firstIndex, int count, byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(ByteBuffer.allocate(12).putLong(firstIndex).putInt(count).array());
        crc.update(data);
        return (int) crc.getValue();
    }

    static byte[] encodeHeader(RecordingHeader header) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.write(MAGIC);
            output.writeInt(VERSION);
            output.writeUTF(header.getComputerName());
            output.writeByte(header.getAddressBits());
            output.writeInt(header.getRegisters().size());
            for (RecordingHeader.Register register : header.getRegisters()) {
                output.writeUTF(register.getName());
                output.writeByte(register.getBits());
            }
        }
        return bytes.toByteArray();
    }

    private static RecordingHeader readHeader(DataInputStream input) throws IOException {
        byte[] magic = new byte[MAGIC.length];
        try {
            input.readFully(magic, 0, 4);
            if (ByteBuffer.wrap(magic, 0, 4).getInt() == DEVELOP_MAGIC) {
                throw new IOException("The recording was made by a development version of emuStudio. Its format is "
                        + "no longer supported; record it again.");
            }
            input.readFully(magic, 4, MAGIC.length - 4);
        } catch (EOFException e) {
            throw new IOException("The file is not a recording of emuStudio.");
        }
        if (!Arrays.equals(magic, MAGIC)) {
            throw new IOException("The file is not a recording of emuStudio.");
        }
        try {
            int version = input.readInt();
            if (version > VERSION) {
                throw new IOException("The recording was made by a newer version of emuStudio (format " + version
                        + "). Update emuStudio to open it.");
            } else if (version < 1) {
                throw new IOException("The header of the recording is damaged.");
            }
            String computerName = input.readUTF();
            int addressBits = input.readUnsignedByte();
            int count = input.readInt();
            if (count < 0 || count > MAX_REGISTERS) {
                throw new IOException("The header of the recording is damaged.");
            }
            List<RecordingHeader.Register> registers = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                registers.add(new RecordingHeader.Register(input.readUTF(), input.readUnsignedByte()));
            }
            return new RecordingHeader(computerName, addressBits, registers);
        } catch (EOFException | IllegalArgumentException e) {
            throw new IOException("The header of the recording is damaged.", e);
        }
    }

    private static void readFully(FileChannel channel, ByteBuffer buffer, long position) throws IOException {
        long at = position;
        while (buffer.hasRemaining()) {
            int read = channel.read(buffer, at);
            if (read < 0) {
                throw new EOFException("The recording ends too early");
            }
            at += read;
        }
    }

    @FunctionalInterface
    interface PageSupplier {
        EncodedPage get(int page) throws IOException;
    }

    static final class Opened {
        final RecordingHeader header;
        final FilePageStore store;
        final String warning;

        Opened(RecordingHeader header, FilePageStore store, String warning) {
            this.header = header;
            this.store = store;
            this.warning = warning;
        }
    }

    private static final class Frame {
        final long position;
        final int length;
        final long firstIndex;
        final int count;

        Frame(long position, int length, long firstIndex, int count) {
            this.position = position;
            this.length = length;
            this.firstIndex = firstIndex;
            this.count = count;
        }
    }
}
