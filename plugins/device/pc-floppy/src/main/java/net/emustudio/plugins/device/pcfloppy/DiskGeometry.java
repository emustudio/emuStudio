/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import java.util.Arrays;
import java.util.Optional;

/**
 * 40-cylinder diskette layouts of 512-byte sectors.
 */
enum DiskGeometry {
    FLOPPY_160(1, 8),
    FLOPPY_180(1, 9),
    FLOPPY_320(2, 8),
    FLOPPY_360(2, 9);

    static final int CYLINDERS = 40;

    final int heads, sectorsPerTrack, sectors;

    DiskGeometry(int heads, int sectorsPerTrack) {
        this.heads = heads;
        this.sectorsPerTrack = sectorsPerTrack;
        sectors = CYLINDERS * heads * sectorsPerTrack;
    }

    static Optional<DiskGeometry> findByCapacity(long bytes) {
        return Arrays.stream(values()).filter(geometry -> (long) geometry.sectors * DiskDrive.SECTOR_BYTES == bytes).findFirst();
    }

    @Override
    public String toString() {
        return sectors / 2 + " KiB";
    }
}
