/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88tap;

import net.emustudio.plugins.device.mits88tap.api.PaperTapeContext;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Paper tape reader and punch, with the behavior of PTR and PTP devices of the simh AltairZ80 emulator.
 * <p>
 * The status has bit 0 set if the reader has data, and bit 1 always, because the punch is always ready. After the last
 * byte of a tape the reader returns the CP/M end of file once, and then zeros. The value 3 written to the status port
 * clears the end of the tape.
 */
@ThreadSafe
public final class PaperTapeUnit implements PaperTapeContext {
    private static final Logger LOGGER = LoggerFactory.getLogger(PaperTapeUnit.class);

    static final int CAN_READ = 1;
    static final int CAN_WRITE = 2;
    static final int RESET = 3;
    static final int CPM_END_OF_FILE = 0x1A;

    private final int statusPort;
    private final int dataPort;
    private volatile Runnable changeListener = () -> {
    };

    @GuardedBy("this")
    private Path readerPath; // null if the reader is empty
    @GuardedBy("this")
    private byte[] readerData = new byte[0];
    @GuardedBy("this")
    private int readerPosition;
    @GuardedBy("this")
    private boolean endOfTape;
    @GuardedBy("this")
    private Path punchPath; // null if the punch is empty
    @GuardedBy("this")
    private OutputStream punch;
    @GuardedBy("this")
    private long punchedCount;

    PaperTapeUnit(int statusPort, int dataPort) {
        this.statusPort = statusPort;
        this.dataPort = dataPort;
    }

    /**
     * Sets a listener called after any change of the tapes, on the thread which made the change.
     *
     * @param listener listener
     */
    public void setChangeListener(Runnable listener) {
        changeListener = Objects.requireNonNull(listener);
    }

    @Override
    public Class<Byte> getDataType() {
        return Byte.class;
    }

    @Override
    public boolean canRead() {
        return true;
    }

    @Override
    public boolean canWrite() {
        return true;
    }

    @Override
    public synchronized Byte read(int portAddress) {
        int port = portAddress & 0xFF;
        if (port == statusPort) {
            return (byte) (CAN_WRITE | (readerPath != null && !endOfTape ? CAN_READ : 0));
        }
        return port == dataPort ? readTape() : (byte) 0xFF;
    }

    @Override
    public synchronized void write(int portAddress, Byte data) {
        int port = portAddress & 0xFF;
        if (port == statusPort && data == RESET) {
            endOfTape = false;
        } else if (port == dataPort) {
            punchTape(data);
        }
    }

    @GuardedBy("this")
    private byte readTape() {
        if (readerPath == null || endOfTape) {
            return 0;
        }
        if (readerPosition == readerData.length) {
            endOfTape = true;
            return CPM_END_OF_FILE;
        }
        byte data = readerData[readerPosition++];
        changeListener.run();
        return data;
    }

    @GuardedBy("this")
    private void punchTape(byte data) {
        if (punch == null) {
            return;
        }
        try {
            punch.write(data);
            punchedCount++;
            changeListener.run();
        } catch (IOException e) {
            LOGGER.error("Cannot write to paper tape {}; it is removed from the punch", punchPath, e);
            detachPunch();
        }
    }

    @Override
    public synchronized void attachReader(Path path) throws IOException {
        if (isSameFile(path, punchPath)) {
            throw new IOException("The tape is in the punch: " + path);
        }
        readerData = Files.readAllBytes(path);
        readerPath = path;
        rewindReader();
    }

    @Override
    public synchronized void detachReader() {
        readerData = new byte[0];
        readerPath = null;
        rewindReader();
    }

    @Override
    public synchronized void rewindReader() {
        readerPosition = 0;
        endOfTape = false;
        changeListener.run();
    }

    @Override
    public synchronized void attachPunch(Path path) throws IOException {
        if (isSameFile(path, readerPath)) {
            throw new IOException("The tape is in the reader: " + path);
        }
        detachPunch();
        punch = Files.newOutputStream(path);
        punchPath = path;
        changeListener.run();
    }

    @Override
    public synchronized void detachPunch() {
        if (punch != null) {
            try {
                punch.close();
            } catch (IOException e) {
                LOGGER.error("Cannot close paper tape {}", punchPath, e);
            }
            punch = null;
            punchPath = null;
            punchedCount = 0;
            changeListener.run();
        }
    }

    @Override
    public synchronized Optional<Path> getReaderPath() {
        return Optional.ofNullable(readerPath);
    }

    @Override
    public synchronized Optional<Path> getPunchPath() {
        return Optional.ofNullable(punchPath);
    }

    @Override
    public synchronized int getReaderPosition() {
        return readerPosition;
    }

    @Override
    public synchronized int getReaderLength() {
        return readerData.length;
    }

    public synchronized long getPunchedCount() {
        return punchedCount;
    }

    private static boolean isSameFile(Path path, Path other) throws IOException {
        return other != null && Files.exists(path) && Files.exists(other) && Files.isSameFile(path, other);
    }
}
