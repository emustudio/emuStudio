/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcserial;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * Files connected to the serial port instead of a terminal. It is used from the emulation thread, except of {@link #close()}.
 */
final class SerialFiles implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(SerialFiles.class);

    private final Path outputFile;
    private final byte[] input;
    private final OutputStream output;
    private int position;
    private volatile boolean working = true;

    /**
     * Reads the input and opens the output, which is overwritten.
     *
     * @param inputFile  bytes to receive, or null
     * @param outputFile file for transmitted bytes, or null
     * @throws IOException if a file cannot be used
     */
    SerialFiles(Path inputFile, Path outputFile) throws IOException {
        if (inputFile != null && !Files.isRegularFile(inputFile)) {
            throw new IOException("Input is not a regular file: " + inputFile);
        }
        if (outputFile != null && Files.exists(outputFile, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(outputFile)) {
                throw new IOException("Output is not a regular file: " + outputFile);
            }
            if (inputFile != null && Files.isSameFile(inputFile, outputFile)) {
                throw new IOException("Input and output must be different files: " + outputFile);
            }
        }
        this.outputFile = outputFile;
        this.input = inputFile == null ? new byte[0] : Files.readAllBytes(inputFile);
        this.output = outputFile == null ? OutputStream.nullOutputStream() : Files.newOutputStream(outputFile);
    }

    /**
     * Reads the next byte.
     *
     * @return the byte, or -1 at the end of the input
     */
    int read() {
        return position < input.length ? Byte.toUnsignedInt(input[position++]) : -1;
    }

    /**
     * Writes a byte. After the first failure, bytes are ignored and {@link #isWorking()} returns false.
     *
     * @param data the byte
     */
    void write(int data) {
        if (!working) {
            return;
        }
        try {
            output.write(data);
        } catch (IOException e) {
            working = false;
            LOGGER.error("Cannot write to {}", outputFile, e);
        }
    }

    boolean isWorking() {
        return working;
    }

    void rewind() {
        position = 0;
    }

    @Override
    public void close() {
        try {
            output.close();
        } catch (IOException e) {
            LOGGER.error("Cannot close {}", outputFile, e);
        }
    }
}
