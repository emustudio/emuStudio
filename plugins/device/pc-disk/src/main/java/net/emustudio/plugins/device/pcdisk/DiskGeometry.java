/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import java.util.Optional;

/** Sector layouts supported by the IBM Xebec adapter. */
public enum DiskGeometry {
    /** IBM Xebec drive type 0. */
    XEBEC_5("5 MB", 306, 2, 17, 0),
    /** IBM Xebec drive type 3. */
    XEBEC_10("10 MB", 306, 4, 17, 3),
    /** IBM Xebec drive type 2. */
    XEBEC_15("15 MB", 306, 6, 17, 2),
    /** IBM Xebec drive type 1. */
    XEBEC_25("25 MB", 375, 8, 17, 1);

    private final String label;
    private final int cylinders, heads, sectorsPerTrack, switchType;

    DiskGeometry(String label, int cylinders, int heads, int sectorsPerTrack, int switchType) {
        this.label = label;
        this.cylinders = cylinders;
        this.heads = heads;
        this.sectorsPerTrack = sectorsPerTrack;
        this.switchType = switchType;
    }

    /**
     * Resolve a layout from its raw image capacity.
     * @param sectors capacity in 512-byte sectors
     * @return matching layout if the geometry is supported
     */
    static Optional<DiskGeometry> find(int sectors) {
        for (DiskGeometry geometry : values()) {
            if (geometry.sectors() == sectors) return Optional.of(geometry);
        }
        return Optional.empty();
    }

    /** @return number of cylinders */
    public int cylinders() { return cylinders; }

    /** @return number of heads */
    public int heads() { return heads; }

    /** @return number of sectors on each track */
    public int sectorsPerTrack() { return sectorsPerTrack; }

    /** @return total number of 512-byte sectors */
    public int sectors() { return cylinders * heads * sectorsPerTrack; }

    /** @return option ROM drive-type switch value */
    public int switchType() { return switchType; }

    @Override public String toString() { return label; }
}
