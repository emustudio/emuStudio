/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.emulib.io.cpmfs.CpmFileSystem;
import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Disk controller with several drives. Methods can be called while the computer runs.
 */
@ThreadSafe
public interface DriveController extends AutoCloseable {

    int getDriveCount();

    /**
     * @param drive drive index
     * @return name of the drive for the user
     */
    String getDriveName(int drive);

    Optional<Path> getImage(int drive);

    boolean isReadOnly(int drive);

    /**
     * Mounts an image. It replaces the image which is in the drive.
     *
     * @param drive    drive index
     * @param image    image file
     * @param readOnly true if the computer cannot write to the image
     * @throws IOException if the image cannot be used; the drive then keeps the previous image
     */
    void attach(int drive, Path image, boolean readOnly) throws IOException;

    void detach(int drive) throws IOException;

    /**
     * Creates a new empty image.
     *
     * @param image file, which must not exist
     * @throws IOException if the file exists, or it cannot be written
     */
    void createImage(Path image) throws IOException;

    int getSectorSize(int drive);

    int getSectorsPerTrack(int drive);

    int getTracks(int drive);

    boolean isGeometryEditable();

    /**
     * Changes the geometry of a drive.
     *
     * @throws IllegalArgumentException      if the values are not supported
     * @throws UnsupportedOperationException if the geometry is not editable
     */
    void setGeometry(int drive, int sectorSize, int sectorsPerTrack);

    /**
     * @return description of the last operation, for the user
     */
    String getActivity();

    /**
     * @return format of new CP/M images, and of the mounted images with the default geometry
     */
    CpmFormat getCpmFormat();

    /**
     * Works with CP/M files of a mounted image. The computer cannot access the disks until the operation ends.
     *
     * @param drive     drive index
     * @param image     image which must be in the drive
     * @param write     true if the operation changes the files. All changes are written after it ends without an error;
     *                  otherwise nothing is written.
     * @param operation operation
     * @return result of the operation
     * @throws IOException if the image is not a CP/M disk, it is write protected, the drive has another image, or the
     *                     computer transfers data just now
     */
    <T> T accessCpm(int drive, Path image, boolean write, CpmOperation<T> operation) throws IOException;

    /**
     * Sets a listener called after any change, on the thread which made the change.
     *
     * @param listener listener
     */
    void setChangeListener(Runnable listener);

    void reset();

    @Override
    void close();

    interface CpmOperation<T> {
        T run(CpmFileSystem fileSystem) throws IOException;
    }
}
