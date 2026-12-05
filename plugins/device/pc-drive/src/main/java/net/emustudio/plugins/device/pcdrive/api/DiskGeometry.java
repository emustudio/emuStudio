/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdrive.api;

import java.util.List;
import java.util.Optional;

/** Sector layouts supported by the PC diskette and IBM Xebec adapters. */
public enum DiskGeometry {
    /** Single-sided, eight sectors per track. */
    FLOPPY_160("160 KiB", 40, 1, 8, -1),
    /** Single-sided, nine sectors per track. */
    FLOPPY_180("180 KiB", 40, 1, 9, -1),
    /** Double-sided, eight sectors per track. */
    FLOPPY_320("320 KiB", 40, 2, 8, -1),
    /** Double-sided, nine sectors per track. */
    FLOPPY_360("360 KiB", 40, 2, 9, -1),
    /** IBM Xebec drive type 0. */
    XEBEC_5("5 MB", 306, 2, 17, 0),
    /** IBM Xebec drive type 3. */
    XEBEC_10("10 MB", 306, 4, 17, 3),
    /** IBM Xebec drive type 2. */
    XEBEC_15("15 MB", 306, 6, 17, 2),
    /** IBM Xebec drive type 1. */
    XEBEC_25("25 MB", 375, 8, 17, 1);

    private static final List<DiskGeometry> FLOPPY = List.of(FLOPPY_160, FLOPPY_180, FLOPPY_320, FLOPPY_360);
    private static final List<DiskGeometry> FIXED = List.of(XEBEC_5, XEBEC_10, XEBEC_15, XEBEC_25);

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
     * List the layouts of one drive family in capacity order.
     * @param floppy true for floppy media, false for Xebec fixed disks
     * @return layouts supported by that adapter
     */
    public static List<DiskGeometry> layouts(boolean floppy) {
        return floppy ? FLOPPY : FIXED;
    }

    /**
     * Resolve a layout from its raw image capacity.
     * @param floppy true for floppy media, false for Xebec fixed disks
     * @param sectors capacity in 512-byte sectors
     * @return matching layout if the geometry is supported
     */
    public static Optional<DiskGeometry> find(boolean floppy, int sectors) {
        for (DiskGeometry geometry : layouts(floppy)) {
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

    /** @return option ROM drive-type switch value, or {@code -1} for floppy media */
    public int switchType() { return switchType; }

    @Override public String toString() { return label; }
}
