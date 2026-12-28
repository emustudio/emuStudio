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
package net.emustudio.plugins.device.vt100;

import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Copy of the printed bytes in a file or in the console. It is buffered, and flushed after a new line and when somebody
 * waits for it.
 */
@ThreadSafe
public class Output {
    private static final Logger LOGGER = LoggerFactory.getLogger(Output.class);

    private final Path file;
    private final String name;
    @GuardedBy("this")
    private OutputStream stream;

    /**
     * Creates an output to a file. The file is created or emptied at {@link #reset()}.
     *
     * @param file file
     */
    public Output(Path file) {
        this.file = file;
        this.name = file.toString();
    }

    /**
     * Creates an output to the console.
     *
     * @param console standard output
     */
    public Output(OutputStream console) {
        this.file = null;
        this.name = "console";
        this.stream = new BufferedOutputStream(console);
    }

    /**
     * Starts again: the file is emptied. The console only gets the rest of the output.
     */
    public synchronized void reset() {
        if (file == null) {
            flush();
            return;
        }
        close();
        try {
            stream = new BufferedOutputStream(Files.newOutputStream(file));
        } catch (IOException e) {
            LOGGER.error("Cannot write the output to {}", name, e);
        }
    }

    public synchronized void write(byte value) {
        if (stream != null) {
            try {
                stream.write(value);
                if (value == '\n') {
                    stream.flush();
                }
            } catch (IOException e) {
                failed(e);
            }
        }
    }

    public synchronized void flush() {
        if (stream != null) {
            try {
                stream.flush();
            } catch (IOException e) {
                failed(e);
            }
        }
    }

    /**
     * Flushes the output, and closes the file.
     */
    public synchronized void close() {
        if (stream != null) {
            try {
                if (file == null) {
                    stream.flush();
                } else {
                    stream.close();
                    stream = null;
                }
            } catch (IOException e) {
                failed(e);
            }
        }
    }

    @GuardedBy("this")
    private void failed(IOException e) {
        LOGGER.error("Cannot write the output to {}; the output stops", name, e);
        stream = null;
    }
}
