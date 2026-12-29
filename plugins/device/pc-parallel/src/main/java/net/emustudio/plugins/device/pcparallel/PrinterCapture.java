/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcparallel;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;

final class PrinterCapture implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(PrinterCapture.class);
    private static final int CAPACITY = 16 * 1024 * 1024;
    private static final int CHUNK_SIZE = 8 * 1024;

    private final Path path;
    private final Thread writer;
    private byte[] bytes = new byte[256];
    private int size;
    private int written;
    private boolean closing;
    private volatile IOException failure;

    /** Keeps the output only in memory. */
    PrinterCapture() {
        path = null;
        writer = null;
    }

    PrinterCapture(Path path, String portName) throws IOException {
        this.path = path;
        if (path == null) {
            writer = null;
        } else {
            OutputStream stream = Files.newOutputStream(path, APPEND, CREATE);
            writer = new Thread(() -> writeOutput(stream, path), "Printer " + portName + " capture");
            writer.setDaemon(true);
            writer.start();
        }
    }

    /**
     * Returns the output file, or null if the output is only in memory.
     */
    Path path() {
        return path;
    }

    synchronized boolean hasRoom() {
        return !closing && size < CAPACITY;
    }

    synchronized boolean append(int data) {
        if (!hasRoom()) return false;
        if (size == bytes.length) bytes = Arrays.copyOf(bytes, bytes.length * 2);
        bytes[size++] = (byte) data;
        if (writer != null) notifyAll();
        return true;
    }

    boolean usesPath(Path candidate) throws IOException {
        return path != null && (path.equals(candidate.toAbsolutePath().normalize())
                || (Files.exists(path) && Files.exists(candidate) && Files.isSameFile(path, candidate)));
    }

    synchronized boolean clear() {
        if (writer != null && failure == null && written < size) return false;
        size = 0;
        written = 0;
        return true;
    }

    synchronized int size() {
        return size;
    }

    synchronized byte[] snapshot() {
        return Arrays.copyOf(bytes, size);
    }

    synchronized byte[] snapshotFrom(int offset) {
        return Arrays.copyOfRange(bytes, Math.min(offset, size), size);
    }

    IOException failure() {
        return failure;
    }

    private synchronized int copyPending(byte[] chunk) throws InterruptedException {
        while (!closing && written == size) wait();
        int count = Math.min(size - written, chunk.length);
        System.arraycopy(bytes, written, chunk, 0, count);
        return count;
    }

    private void writeOutput(OutputStream stream, Path path) {
        try (stream) {
            var chunk = new byte[CHUNK_SIZE];
            int count;
            while ((count = copyPending(chunk)) > 0) {
                stream.write(chunk, 0, count);
                synchronized (this) {
                    written += count;
                }
            }
        } catch (IOException error) {
            failure = error;
            LOGGER.error("Cannot capture printer output in {}", path, error);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        synchronized (this) {
            closing = true;
            notifyAll();
        }
        if (writer == null) return;
        try {
            writer.join();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
