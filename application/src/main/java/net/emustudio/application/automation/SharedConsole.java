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
package net.emustudio.application.automation;

import net.emustudio.emulib.application.Console;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Objects;

/**
 * Standard input and output, shared by all plugins in automation.
 * <p>
 * The input is read once, by a thread which starts when some plugin first reads or asks what is available, and all
 * of it is kept. Each plugin reads it from the first byte. Closing the input of a plugin ends only that stream: a
 * waiting read returns -1.
 * <p>
 * All plugins write to the same output, and each write is atomic.
 */
@ThreadSafe
public class SharedConsole {
    private final InputStream source;
    private final OutputStream output;
    private final OutputStream sharedOutput = new SharedOutput();
    private final Object lock = new Object();

    @GuardedBy("lock")
    private byte[] data = new byte[4096];
    @GuardedBy("lock")
    private int size;
    @GuardedBy("lock")
    private boolean reading;
    @GuardedBy("lock")
    private boolean ended;
    @GuardedBy("lock")
    private IOException error;

    public SharedConsole(InputStream source, OutputStream output) {
        this.source = Objects.requireNonNull(source);
        this.output = Objects.requireNonNull(output);
    }

    /**
     * @return console over the standard input and output of the process
     */
    public static SharedConsole standard() {
        return new SharedConsole(System.in, new FileOutputStream(FileDescriptor.out));
    }

    /**
     * Creates the console of one plugin.
     *
     * @return console whose input begins with the first byte of the standard input
     */
    public Console forPlugin() {
        InputStream input = new PluginInput();
        return new Console() {
            @Override
            public InputStream in() {
                return input;
            }

            @Override
            public OutputStream out() {
                return sharedOutput;
            }
        };
    }

    @GuardedBy("lock")
    private void startReading() {
        if (!reading) {
            reading = true;
            Thread reader = new Thread(this::readAll, "emuStudio-standard-input");
            reader.setDaemon(true);
            reader.start();
        }
    }

    private void readAll() {
        byte[] chunk = new byte[4096];
        try {
            int count;
            while ((count = source.read(chunk)) != -1) {
                synchronized (lock) {
                    if (size + count > data.length) {
                        data = Arrays.copyOf(data, Math.max(data.length * 2, size + count));
                    }
                    System.arraycopy(chunk, 0, data, size, count);
                    size += count;
                    lock.notifyAll();
                }
            }
        } catch (IOException e) {
            synchronized (lock) {
                error = e;
            }
        } finally {
            synchronized (lock) {
                ended = true;
                lock.notifyAll();
            }
        }
    }

    private final class PluginInput extends InputStream {
        @GuardedBy("lock")
        private int position;
        @GuardedBy("lock")
        private boolean closed;

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return (read(one, 0, 1) == -1) ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            Objects.checkFromIndexSize(offset, length, buffer.length);
            if (length == 0) {
                return 0;
            }
            synchronized (lock) {
                startReading();
                while (!closed && position == size && !ended) {
                    try {
                        lock.wait();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new InterruptedIOException("Interrupted while waiting for standard input");
                    }
                }
                if (closed) {
                    return -1;
                }
                if (position == size) {
                    if (error != null) {
                        throw new IOException("Standard input cannot be read", error);
                    }
                    return -1;
                }
                int count = Math.min(length, size - position);
                System.arraycopy(data, position, buffer, offset, count);
                position += count;
                return count;
            }
        }

        @Override
        public int available() {
            synchronized (lock) {
                startReading();
                return closed ? 0 : size - position;
            }
        }

        @Override
        public void close() {
            synchronized (lock) {
                closed = true;
                lock.notifyAll();
            }
        }
    }

    private final class SharedOutput extends OutputStream {

        @Override
        public void write(int b) throws IOException {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] buffer, int offset, int length) throws IOException {
            synchronized (output) {
                output.write(buffer, offset, length);
                output.flush();
            }
        }

        @Override
        public void flush() throws IOException {
            synchronized (output) {
                output.flush();
            }
        }

        @Override
        public void close() throws IOException {
            flush();
        }
    }
}
