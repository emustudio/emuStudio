/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcserial;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

final class RawSerialFiles implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(RawSerialFiles.class);
    private final SerialFileInput input;
    private final ArrayBlockingQueue<Integer> output = new ArrayBlockingQueue<>(8192);
    private final Thread writer;
    private volatile IOException failure;
    private volatile boolean closing;

    RawSerialFiles(Path inputPath, Path outputPath, String name) throws IOException {
        if (inputPath != null && !Files.isRegularFile(inputPath)) {
            throw new IOException("Input is not a regular file: " + inputPath);
        }
        if (outputPath != null && Files.exists(outputPath, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(outputPath)) throw new IOException("Output is not a regular file: " + outputPath);
            if (inputPath != null && Files.isSameFile(inputPath, outputPath)) {
                throw new IOException("Serial input and output must use different files");
            }
        }
        input = inputPath == null ? null : new SerialFileInput(inputPath, name);
        try {
            if (outputPath == null) {
                writer = null;
            } else {
                OutputStream stream = new BufferedOutputStream(Files.newOutputStream(outputPath));
                writer = new Thread(() -> writeOutput(stream, outputPath), name + " file output");
                writer.setDaemon(true);
                writer.start();
            }
        } catch (IOException error) {
            if (input != null) input.close();
            throw error;
        }
    }

    int read() {
        return input == null ? -1 : input.read();
    }

    void reset() {
        if (input != null) input.reset();
    }

    boolean write(int data) {
        // The transmitter keeps clocking after a permanent disconnect.
        return writer == null || closing || failure != null || output.offer(data);
    }

    IOException failure() {
        return failure != null || input == null ? failure : input.failure();
    }

    private void writeOutput(OutputStream stream, Path path) {
        try (stream) {
            long flushed = System.nanoTime();
            while (!closing || !output.isEmpty()) {
                Integer data = output.poll(50, TimeUnit.MILLISECONDS);
                if (data != null) stream.write(data);
                long now = System.nanoTime();
                if (now - flushed >= TimeUnit.MILLISECONDS.toNanos(50)) {
                    stream.flush();
                    flushed = now;
                }
            }
        } catch (IOException error) {
            failure = error;
            LOGGER.error("Cannot write serial output {}", path, error);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        closing = true;
        if (input != null) input.close();
        if (writer == null) return;
        try {
            writer.join();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
