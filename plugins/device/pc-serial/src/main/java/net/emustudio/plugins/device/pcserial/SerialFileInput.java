/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcserial;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;

final class SerialFileInput implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(SerialFileInput.class);
    private static final int CHUNK_SIZE = 8 * 1024;
    private static final int WINDOW = 4;
    private final FileChannel file;
    private final Thread reader;
    private final byte[] firstChunk;
    private final ArrayDeque<byte[]> available = new ArrayDeque<>();
    private boolean closed, endOfInput;
    private long nextOffset;
    private int chunkPosition, generation;
    private volatile IOException failure;

    SerialFileInput(Path path, String name) throws IOException {
        file = FileChannel.open(path);
        try {
            firstChunk = readChunk(0);
        } catch (IOException error) {
            file.close();
            throw error;
        }
        reset();
        reader = new Thread(() -> readAhead(path), name + " file input");
        reader.setDaemon(true);
        reader.start();
    }

    synchronized int read() {
        byte[] chunk = available.peek();
        if (chunk == null) return -1;
        int data = chunk[chunkPosition++] & 0xff;
        if (chunkPosition == chunk.length) {
            available.remove();
            chunkPosition = 0;
            notifyAll();
        }
        return data;
    }

    synchronized void reset() {
        available.clear();
        if (firstChunk.length > 0) available.add(firstChunk);
        chunkPosition = 0;
        nextOffset = firstChunk.length;
        endOfInput = nextOffset == 0;
        generation++;
        notifyAll();
    }

    IOException failure() {
        return failure;
    }

    private byte[] readChunk(long offset) throws IOException {
        byte[] bytes = new byte[CHUNK_SIZE];
        int count = file.read(ByteBuffer.wrap(bytes), offset);
        return count == bytes.length ? bytes : Arrays.copyOf(bytes, Math.max(count, 0));
    }

    private void readAhead(Path path) {
        try {
            while (true) {
                int readGeneration;
                long offset;
                synchronized (this) {
                    while (!closed && (endOfInput || available.size() == WINDOW)) wait();
                    if (closed) return;
                    readGeneration = generation;
                    offset = nextOffset;
                }

                byte[] chunk = readChunk(offset);

                synchronized (this) {
                    if (readGeneration != generation) continue;
                    if (closed) return;
                    if (chunk.length == 0) {
                        endOfInput = true;
                    } else {
                        available.add(chunk);
                        nextOffset += chunk.length;
                    }
                }
            }
        } catch (IOException error) {
            synchronized (this) {
                if (closed) return;
            }
            failure = error;
            LOGGER.error("Cannot read serial input {}", path, error);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        synchronized (this) {
            closed = true;
            notifyAll();
        }
        try {
            file.close();
            reader.join();
        } catch (IOException error) {
            LOGGER.error("Cannot close serial input", error);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
