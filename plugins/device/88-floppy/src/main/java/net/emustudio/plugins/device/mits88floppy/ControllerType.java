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
    DCDD,
    /**
     * 88-MDS with 5.25" minidisk drives. The geometry is fixed. The head is loaded while the drive is selected.
     */
    MDS;

    public static final int MINIDISK_TRACKS = 35;
    public static final int MINIDISK_SECTORS_PER_TRACK = 16;
    public static final int MINIDISK_SECTOR_SIZE = 137;
    public static final int MINIDISK_IMAGE_SIZE = MINIDISK_TRACKS * MINIDISK_SECTORS_PER_TRACK * MINIDISK_SECTOR_SIZE;

    /**
     * Both status registers when no drive responds. Boot loaders find out from bit 3 of register 1 that they must select
     * a drive.
     */
    public static final byte NO_DRIVE_STATUS = (byte) 0xFF;
}
