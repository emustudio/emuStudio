/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;

/**
 * Raw disk image with the geometry set by the user. Sectors behind the end of the file are empty (E5h).
 */
public final class HardDisk implements AutoCloseable {
    public static final List<Integer> SECTOR_SIZES = List.of(128, 256, 512, 1024);
    public static final int MIN_SECTORS_PER_TRACK = 1;
    public static final int MAX_SECTORS_PER_TRACK = 255;
    static final int DEFAULT_SECTOR_SIZE = 128;
    static final int DEFAULT_SECTORS_PER_TRACK = 32;
    static final int DEFAULT_TRACKS = 2048;

    private int sectorSize = DEFAULT_SECTOR_SIZE;
    private int sectorsPerTrack = DEFAULT_SECTORS_PER_TRACK;
    private FileChannel image;
    private Path imagePath;
    private boolean readOnly;

    static void validateGeometry(int sectorSize, int sectorsPerTrack) {
        if (!SECTOR_SIZES.contains(sectorSize)) {
            throw new IllegalArgumentException("Sector size must be one of " + SECTOR_SIZES);
        }
        if (sectorsPerTrack < MIN_SECTORS_PER_TRACK || sectorsPerTrack > MAX_SECTORS_PER_TRACK) {
            throw new IllegalArgumentException("Sectors per track must be between "
                    + MIN_SECTORS_PER_TRACK + " and " + MAX_SECTORS_PER_TRACK);
        }
    }

    void configure(int sectorSize, int sectorsPerTrack) {
        validateGeometry(sectorSize, sectorsPerTrack);
        this.sectorSize = sectorSize;
        this.sectorsPerTrack = sectorsPerTrack;
    }

    void attach(Path path, boolean readOnly) throws IOException {
        FileChannel replacement = readOnly ? FileChannel.open(path, StandardOpenOption.READ)
                : FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
        close();
        image = replacement;
        imagePath = path;
        this.readOnly = readOnly;
    }

    FileChannel imageChannel() {
        return image;
    }

    boolean isReadOnly() {
        return readOnly;
    }

    boolean isAttached() {
        return image != null;
    }

    Path getImagePath() {
        return imagePath;
    }

    int getSectorSize() {
        return sectorSize;
    }

    int getSectorsPerTrack() {
        return sectorsPerTrack;
    }

    int getTracks() throws IOException {
        if (image == null || image.size() == 0) {
            return DEFAULT_TRACKS;
        }
        long trackSize = (long) sectorsPerTrack * sectorSize;
        return (int) Math.min(0x10000L, (image.size() + trackSize - 1) / trackSize);
    }

    long getCapacity() throws IOException {
        return image == null || image.size() == 0
                ? (long) DEFAULT_TRACKS * sectorsPerTrack * sectorSize
                : image.size();
    }

    byte[] read(int track, int sector) throws IOException {
        byte[] result = new byte[sectorSize];
        Arrays.fill(result, (byte) 0xE5);
        long offset = offset(track, sector);
        if (offset < image.size()) {
            image.position(offset);
            ByteBuffer target = ByteBuffer.wrap(result);
            while (target.hasRemaining() && image.read(target) >= 0) {
                // Short raw images represent unwritten sectors; remaining bytes stay E5h.
            }
        }
        return result;
    }

    void write(int track, int sector, byte[] data) throws IOException {
        if (readOnly) {
            throw new IOException("Image is write protected");
        }
        image.position(offset(track, sector));
        ByteBuffer source = ByteBuffer.wrap(data, 0, sectorSize);
        while (source.hasRemaining()) {
            image.write(source);
        }
    }

    private long offset(int track, int sector) {
        return ((long) track * sectorsPerTrack + sector) * sectorSize;
    }

    @Override
    public void close() throws IOException {
        if (image != null) {
            image.close();
            image = null;
        }
        imagePath = null;
        readOnly = false;
    }
}
