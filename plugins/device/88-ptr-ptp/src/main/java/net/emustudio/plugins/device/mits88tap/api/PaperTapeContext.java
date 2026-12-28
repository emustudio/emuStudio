/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88tap.api;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Paper tape reader and punch. Other devices can change the tapes.
 * <p>
 * Methods {@link #read(int)} and {@link #write(int, Object)} access the status and data through CPU ports, as the CPU
 * does.
 */
@ThreadSafe
public interface PaperTapeContext extends DeviceContext<Byte> {

    /**
     * Puts a tape to the reader, at its beginning. It replaces the previous tape.
     *
     * @param path file with the tape
     * @throws IOException if the file cannot be read, or it is in the punch. The previous tape then stays.
     */
    void attachReader(Path path) throws IOException;

    /**
     * Removes the tape from the reader. Nothing happens if the reader is empty.
     */
    void detachReader();

    /**
     * Moves the tape in the reader to its beginning.
     */
    void rewindReader();

    /**
     * Puts an empty tape to the punch. It replaces the previous tape.
     *
     * @param path file for the tape. If it exists, its content is deleted.
     * @throws IOException if the file cannot be written, or it is in the reader
     */
    void attachPunch(Path path) throws IOException;

    /**
     * Removes the tape from the punch and closes its file. Nothing happens if the punch is empty.
     */
    void detachPunch();

    /**
     * Returns the tape in the reader.
     *
     * @return file; empty if there is no tape
     */
    Optional<Path> getReaderPath();

    /**
     * Returns the tape in the punch.
     *
     * @return file; empty if there is no tape
     */
    Optional<Path> getPunchPath();

    /**
     * Returns the number of bytes which were read already.
     *
     * @return position of the tape in the reader
     */
    int getReaderPosition();

    /**
     * Returns the length of the tape in the reader.
     *
     * @return number of bytes; 0 if there is no tape
     */
    int getReaderLength();
}
