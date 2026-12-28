/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import java.util.Optional;

/**
 * Sector layouts supported by the IBM Xebec adapter, with their option ROM drive-type switch values.
 */
enum DiskGeometry {
    XEBEC_5("5 MB", 306, 2, 0),
    XEBEC_10("10 MB", 306, 4, 3),
    XEBEC_15("15 MB", 306, 6, 2),
    XEBEC_25("25 MB", 375, 8, 1);

    final int sectorsPerTrack = 17;
    final int cylinders, heads, switchType, sectors;
    private final String label;

    DiskGeometry(String label, int cylinders, int heads, int switchType) {
        this.label = label;
        this.cylinders = cylinders;
        this.heads = heads;
        this.switchType = switchType;
        sectors = cylinders * heads * sectorsPerTrack;
    }

    static Optional<DiskGeometry> findByCapacity(long bytes) {
        for (DiskGeometry geometry : values()) {
            if ((long) geometry.sectors * DiskDrive.SECTOR_BYTES == bytes) return Optional.of(geometry);
        }
        return Optional.empty();
    }

    @Override
    public String toString() {
        return label;
    }
}
