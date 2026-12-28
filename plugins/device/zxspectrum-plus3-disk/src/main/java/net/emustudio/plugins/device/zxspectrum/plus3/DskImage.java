/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.plus3;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Disk image in the format of the emulator CPCEMU. It keeps the order of sectors on the disk and their IDs. It is immutable.
 */
public final class DskImage {
    private static final int HEADER_BYTES = 0x100;
    private static final int MAX_IMAGE_BYTES = 32 * 1024 * 1024;
    public final Path path;
    public final boolean extended;
    final int cylinders;
    final int sides;
    private final List<List<Sector>> tracks;

    private DskImage(Path path, byte[] image) throws IOException {
        this.path = path;
        extended = image.length >= HEADER_BYTES && hasPrefix(image, 0, "EXTENDED");
        if (image.length < HEADER_BYTES || (!extended && !hasPrefix(image, 0, "MV - CPC"))) {
            throw new IOException("Expected a standard or extended DSK image");
        }
        cylinders = unsigned(image, 0x30);
        sides = unsigned(image, 0x31);
        int trackCount = cylinders * sides;
        if (cylinders == 0 || sides < 1 || sides > 2 || (extended && trackCount > HEADER_BYTES - 0x34)) {
            throw new IOException("Invalid DSK geometry");
        }

        tracks = new ArrayList<>(trackCount);
        int offset = HEADER_BYTES;
        for (int i = 0; i < trackCount; i++) {
            int trackSize = extended ? unsigned(image, 0x34 + i) * HEADER_BYTES : littleEndian(image, 0x32);
            if (extended && trackSize == 0) {
                tracks.add(List.of());
                continue;
            }
            if (trackSize < HEADER_BYTES || offset + trackSize > image.length) {
                throw new IOException("Invalid or truncated DSK track " + i);
            }
            tracks.add(readTrack(image, offset, trackSize));
            offset += trackSize;
        }
    }

    /**
     * Reads a disk image.
     *
     * @param path file
     * @return image
     * @throws IOException if the file cannot be read, or it is not a valid image
     */
    public static DskImage open(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            throw new IOException("DSK image is missing or is not a regular file: " + path);
        }
        try (InputStream input = Files.newInputStream(path)) {
            byte[] image = input.readNBytes(MAX_IMAGE_BYTES + 1);
            if (image.length > MAX_IMAGE_BYTES) {
                throw new IOException("DSK image is too large");
            }
            return new DskImage(path, image);
        }
    }

    private static boolean hasPrefix(byte[] image, int offset, String prefix) {
        byte[] signature = prefix.getBytes(StandardCharsets.US_ASCII);
        return Arrays.equals(image, offset, offset + signature.length, signature, 0, signature.length);
    }

    private static int littleEndian(byte[] data, int offset) {
        return unsigned(data, offset) | unsigned(data, offset + 1) << 8;
    }

    private static int unsigned(byte[] data, int offset) {
        return data[offset] & 0xFF;
    }

    List<Sector> track(int cylinder, int head) {
        return cylinder >= 0 && cylinder < cylinders && head >= 0 && head < sides
                ? tracks.get(cylinder * sides + head) : List.of();
    }

    private List<Sector> readTrack(byte[] image, int offset, int trackSize) throws IOException {
        int count = unsigned(image, offset + 0x15);
        if (!hasPrefix(image, offset, "Track-Info\r\n") || 0x18 + count * 8 > HEADER_BYTES) {
            throw new IOException("Invalid DSK track header");
        }
        List<Sector> sectors = new ArrayList<>(count);
        int dataOffset = offset + HEADER_BYTES;
        int trackSizeCode = unsigned(image, offset + 0x14);
        for (int sector = 0; sector < count; sector++) {
            int id = offset + 0x18 + sector * 8;
            int sizeCode = unsigned(image, id + 3);
            if (sizeCode > 7 || (!extended && trackSizeCode > 7)) {
                throw new IOException("Invalid DSK sector size code");
            }
            int length = extended ? littleEndian(image, id + 6) : 128 << trackSizeCode;
            if (dataOffset + length > offset + trackSize) {
                throw new IOException("Truncated DSK sector");
            }
            sectors.add(new Sector(unsigned(image, id), unsigned(image, id + 1), unsigned(image, id + 2), sizeCode,
                    unsigned(image, id + 4), unsigned(image, id + 5),
                    Arrays.copyOfRange(image, dataOffset, dataOffset + length)));
            dataOffset += length;
        }
        return sectors;
    }

    static final class Sector {
        final int cylinder;
        final int head;
        final int id;
        final int sizeCode;
        final int status1;
        final int status2;
        final byte[] data;

        private Sector(int cylinder, int head, int id, int sizeCode, int status1, int status2, byte[] data) {
            this.cylinder = cylinder;
            this.head = head;
            this.id = id;
            this.sizeCode = sizeCode;
            this.status1 = status1;
            this.status2 = status2;
            this.data = data;
        }
    }
}
