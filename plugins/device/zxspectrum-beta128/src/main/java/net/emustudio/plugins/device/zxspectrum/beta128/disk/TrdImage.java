/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128.disk;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

/** A TRD image stores 256-byte sectors in cylinder, head, sector order. */
public final class TrdImage implements AutoCloseable {
    public static final int SECTOR_SIZE = 256;
    public static final int SECTORS_PER_TRACK = 16;
    static final int DIRECTORY_BYTES = 8 * SECTOR_SIZE;
    static final int SYSTEM_SECTOR_END = DIRECTORY_BYTES + SECTOR_SIZE;
    static final int FIRST_FREE_SECTOR = DIRECTORY_BYTES + 0xE1;
    static final int FIRST_FREE_TRACK = DIRECTORY_BYTES + 0xE2;
    static final int DISK_TYPE = DIRECTORY_BYTES + 0xE3;
    static final int FILE_COUNT = DIRECTORY_BYTES + 0xE4;
    static final int FREE_SECTORS = DIRECTORY_BYTES + 0xE5;
    static final int FORMAT_MARKER = DIRECTORY_BYTES + 0xE7;
    static final int DELETED_COUNT = DIRECTORY_BYTES + 0xF4;
    static final int LABEL = DIRECTORY_BYTES + 0xF5;

    private final Path path;
    private final FileChannel channel;
    private final FileLock lock;
    private final boolean writable;
    private final Geometry geometry;

    private TrdImage(Path path, FileChannel channel, FileLock lock, boolean writable) throws IOException {
        this.path = path;
        this.channel = channel;
        this.lock = lock;
        this.writable = writable;
        long length = channel.size();
        if (length < SYSTEM_SECTOR_END || length % SECTOR_SIZE != 0) {
            throw new IOException("Invalid TRD image length: " + length);
        }
        byte[] header = read(0, SYSTEM_SECTOR_END);
        if (header[FORMAT_MARKER] != 0x10) {
            throw new IOException("Missing TR-DOS information sector");
        }
        geometry = Geometry.ofType(Byte.toUnsignedInt(header[DISK_TYPE]));
        if (length > (long) geometry.sectorCount() * SECTOR_SIZE) {
            throw new IOException("TRD image exceeds its declared geometry");
        }
    }

    public static TrdImage open(Path path, boolean writable) throws IOException {
        Path resolved = path.toAbsolutePath().normalize();
        if (!Files.isRegularFile(resolved)) {
            throw new IOException("TRD image is missing or is not a regular file: " + path);
        }
        FileChannel channel = writable ? FileChannel.open(resolved, READ, WRITE) : FileChannel.open(resolved, READ);
        try {
            FileLock lock = channel.tryLock(0, Long.MAX_VALUE, !writable);
            if (lock == null) {
                throw new IOException("TRD image is in use: " + path);
            }
            return new TrdImage(resolved, channel, lock, writable);
        } catch (IOException | RuntimeException error) {
            try {
                channel.close();
            } catch (IOException closeError) {
                error.addSuppressed(closeError);
            }
            if (error instanceof OverlappingFileLockException) {
                throw new IOException("TRD image is in use: " + path, error);
            }
            throw error;
        }
    }

    public static TrdImage mount(Path path) throws IOException {
        try {
            return open(path, true);
        } catch (AccessDeniedException readOnly) {
            return open(path, false);
        }
    }

    public static void create(Path path, int cylinders, int sides, String label) throws IOException {
        Geometry geometry = Geometry.ofDimensions(cylinders, sides);
        byte[] disk = new byte[geometry.sectorCount() * SECTOR_SIZE];
        disk[FIRST_FREE_TRACK] = 1;
        disk[DISK_TYPE] = (byte) geometry.type;
        putWord(disk, FREE_SECTORS, geometry.sectorCount() - SECTORS_PER_TRACK);
        disk[FORMAT_MARKER] = 0x10;
        java.util.Arrays.fill(disk, DIRECTORY_BYTES + 0xEA, DIRECTORY_BYTES + 0xF3, (byte) ' ');
        System.arraycopy(TrdFile.textField(label, 8), 0, disk, LABEL, 8);
        Files.write(path, disk, CREATE_NEW, WRITE);
    }

    public Path path() {
        return path;
    }

    public boolean writable() {
        return writable;
    }

    public Geometry geometry() {
        return geometry;
    }

    public byte[] readSector(int cylinder, int head, int sector) throws IOException {
        return read(sectorOffset(cylinder, head, sector), SECTOR_SIZE);
    }

    public void writeSector(int cylinder, int head, int sector, byte[] data) throws IOException {
        if (data.length != SECTOR_SIZE) {
            throw new IllegalArgumentException("TRD sectors contain 256 bytes");
        }
        write(sectorOffset(cylinder, head, sector), data);
        flush();
    }

    byte[] read(int offset, int length) throws IOException {
        return read(offset, length, false);
    }

    byte[] readFileData(int offset, int length) throws IOException {
        return read(offset, length, true);
    }

    private byte[] read(int offset, int length, boolean requireComplete) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(length);
        while (buffer.hasRemaining()) {
            if (channel.read(buffer, offset + buffer.position()) < 0) {
                if (requireComplete) {
                    throw new IOException("TRD file data is truncated");
                }
                // Short TRD images omit the unused sectors at the end.
                break;
            }
        }
        return buffer.array();
    }

    void write(int offset, byte[] bytes) throws IOException {
        if (!writable) {
            throw new IOException("TRD image is write-protected");
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        while (buffer.hasRemaining()) {
            channel.write(buffer, offset + buffer.position());
        }
    }

    void flush() throws IOException {
        channel.force(false);
    }

    private int sectorOffset(int cylinder, int head, int sector) throws IOException {
        if (cylinder < 0 || cylinder >= geometry.cylinders || head < 0 || head >= geometry.sides
                || sector < 1 || sector > SECTORS_PER_TRACK) {
            throw new IOException("Sector outside TRD geometry");
        }
        return ((cylinder * geometry.sides + head) * SECTORS_PER_TRACK + sector - 1) * SECTOR_SIZE;
    }

    @Override
    public void close() throws IOException {
        try (FileChannel ignored = channel; FileLock released = lock) {
            // Release the lock before closing the channel.
        }
    }

    static int word(byte[] data, int offset) {
        return Byte.toUnsignedInt(data[offset]) | Byte.toUnsignedInt(data[offset + 1]) << 8;
    }

    static void putWord(byte[] data, int offset, int value) {
        data[offset] = (byte) value;
        data[offset + 1] = (byte) (value >>> 8);
    }

    public enum Geometry {
        DOUBLE_80(0x16, 80, 2),
        DOUBLE_40(0x17, 40, 2),
        SINGLE_80(0x18, 80, 1),
        SINGLE_40(0x19, 40, 1);

        private final int type;
        public final int cylinders;
        public final int sides;

        Geometry(int type, int cylinders, int sides) {
            this.type = type;
            this.cylinders = cylinders;
            this.sides = sides;
        }

        public int sectorCount() {
            return cylinders * sides * SECTORS_PER_TRACK;
        }

        private static Geometry ofType(int type) throws IOException {
            for (Geometry geometry : values()) {
                if (geometry.type == type) {
                    return geometry;
                }
            }
            throw new IOException(String.format("Unknown TRD disk type $%02X", type));
        }

        private static Geometry ofDimensions(int cylinders, int sides) throws IOException {
            for (Geometry geometry : values()) {
                if (geometry.cylinders == cylinders && geometry.sides == sides) {
                    return geometry;
                }
            }
            throw new IOException("TRD geometry must have 40 or 80 cylinders and one or two sides");
        }
    }
}
