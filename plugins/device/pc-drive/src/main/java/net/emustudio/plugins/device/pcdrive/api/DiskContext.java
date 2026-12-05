/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdrive.api;

import net.emustudio.emulib.plugin.device.DeviceContext;
import java.io.IOException;

/** Sector-linear access to the image currently mounted in a PC drive. */
public interface DiskContext extends DeviceContext<byte[]> {
    /**
     * Size of a raw image sector in bytes.
     */
    int SECTOR_BYTES = 512;

    /**
     * Get the configured capacity of the drive.
     * @return capacity in 512-byte sectors
     */
    int sectors();
    /**
     * Check whether an image is mounted.
     * @return true when reads are available
     */
    boolean isMounted();
    /**
     * Check for write protection.
     * @return true if writes to the mounted image are blocked
     */
    boolean isReadOnly();
    /**
     * Fill the buffer starting at a logical sector.
     * @param generation media generation returned by {@link #generation()}
     * @param sector zero-based logical sector
     * @param data buffer receiving bytes
     * @throws IOException if the image is unavailable or the read fails
     */
    void read(long generation, int sector, byte[] data) throws IOException;
    /**
     * Write bytes starting at a logical sector and flush the image.
     * @param generation media generation returned by {@link #generation()}
     * @param sector zero-based logical sector
     * @param data source buffer
     * @param length number of bytes from the start of the buffer
     * @throws IOException if the image is unavailable, protected, or the write fails
     */
    void write(long generation, int sector, byte[] data, int length) throws IOException;

    /**
     * Read the media generation that identifies the current mount.
     * @return generation to pass to subsequent transfers of the same command
     */
    long generation();

    /**
     * Get the path of the currently mounted image for status displays.
     * @return image path, or an empty string for an empty drive
     */
    String mountedImage();
}
