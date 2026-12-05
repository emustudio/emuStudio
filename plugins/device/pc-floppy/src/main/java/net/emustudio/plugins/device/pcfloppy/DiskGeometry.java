/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import java.util.Optional;

/** Sector layouts supported by the PC diskette adapter. */
public enum DiskGeometry {
    /**
     * Single-sided, eight sectors per track.
     */
    FLOPPY_160("160 KiB", 1, 8),
    /**
     * Single-sided, nine sectors per track.
     */
    FLOPPY_180("180 KiB", 1, 9),
    /**
     * Double-sided, eight sectors per track.
     */
    FLOPPY_320("320 KiB", 2, 8),
    /**
     * Double-sided, nine sectors per track.
     */
    FLOPPY_360("360 KiB", 2, 9);

    private static final int CYLINDERS = 40;

    private final String label;
    private final int heads, sectorsPerTrack;

    DiskGeometry(String label, int heads, int sectorsPerTrack) {
        this.label = label;
        this.heads = heads;
        this.sectorsPerTrack = sectorsPerTrack;
    }

    /**
     * Resolve a layout from its raw image capacity.
     *
     * @param sectors capacity in 512-byte sectors
     * @return matching layout if the geometry is supported
     */
    static Optional<DiskGeometry> find(int sectors) {
        for (DiskGeometry geometry : values()) {
            if (geometry.sectors() == sectors) return Optional.of(geometry);
        }
        return Optional.empty();
    }

    /**
     * @return number of cylinders
     */
    public int cylinders() {
        return CYLINDERS;
    }

    /**
     * @return number of heads
     */
    public int heads() {
        return heads;
    }

    /**
     * @return number of sectors on each track
     */
    public int sectorsPerTrack() {
        return sectorsPerTrack;
    }

    /**
     * @return total number of 512-byte sectors
     */
    public int sectors() {
        return CYLINDERS * heads * sectorsPerTrack;
    }

    @Override
    public String toString() {
        return label;
    }
}
