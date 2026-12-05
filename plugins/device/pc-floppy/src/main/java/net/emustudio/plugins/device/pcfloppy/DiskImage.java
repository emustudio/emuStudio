/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import static net.emustudio.plugins.device.pcfloppy.DiskDrive.SECTOR_BYTES;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Sector-linear image. The lock lasts for the mount, and completed writes are forced to disk.
 */
final class DiskImage implements AutoCloseable {

    private final FileChannel channel;
    private final FileLock lock;

    static DiskImage open(Path path, int bytes, boolean readOnly) throws IOException {
        FileChannel channel = readOnly ? FileChannel.open(path, StandardOpenOption.READ) : FileChannel.open(path, StandardOpenOption.READ, StandardOpenOption.WRITE);
        try {
            FileLock lock = channel.tryLock(0, Long.MAX_VALUE, readOnly);
            if (lock == null) throw new IOException("Image already mounted: " + path);
            if (channel.size() != bytes) throw new IOException(path + " must contain exactly " + bytes + " bytes");
            return new DiskImage(channel, lock);
        } catch (IOException | RuntimeException failure) {
            try {
                channel.close();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private DiskImage(FileChannel channel, FileLock lock) {
        this.channel = channel;
        this.lock = lock;
    }

    void read(int sector, byte[] data) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(data);
        long offset = (long) sector * SECTOR_BYTES;
        while (buffer.hasRemaining()) {
            int count = channel.read(buffer, offset + buffer.position());
            if (count < 0) throw new EOFException("Disk image ended during sector read");
        }
    }

    void write(int sector, byte[] data, int length) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(data, 0, length);
        long offset = (long) sector * SECTOR_BYTES;
        if (offset + length > channel.size()) throw new EOFException("Disk write exceeds image geometry");
        while (buffer.hasRemaining()) channel.write(buffer, offset + buffer.position());
        channel.force(false);
    }

    @Override
    public void close() throws IOException {
        try {
            lock.close();
        } finally {
            channel.close();
        }
    }
}
