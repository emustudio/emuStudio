/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy;

/**
 * Controller boards. They have the same registers and commands, but different drives.
 */
public enum ControllerType {
    /**
     * 88-DCDD with 8" drives. The geometry of each drive can be changed.
     */
    DCDD(0xE7, 0xC1),
    /**
     * 88-MDS with 5.25" minidisk drives. The geometry is fixed. The head is loaded while the drive is selected.
     */
    MDS(0xFF, 0xFF);

    public static final int MINIDISK_TRACKS = 35;
    public static final int MINIDISK_SECTORS_PER_TRACK = 16;
    public static final int MINIDISK_SECTOR_SIZE = 137;
    public static final int MINIDISK_IMAGE_SIZE = MINIDISK_TRACKS * MINIDISK_SECTORS_PER_TRACK * MINIDISK_SECTOR_SIZE;

    /**
     * Status register 1 when no drive responds
     */
    public final byte noDriveStatus1;
    /**
     * Status register 2 when no drive is selected
     */
    public final byte noDriveStatus2;

    ControllerType(int noDriveStatus1, int noDriveStatus2) {
        this.noDriveStatus1 = (byte) noDriveStatus1;
        this.noDriveStatus2 = (byte) noDriveStatus2;
    }
}
