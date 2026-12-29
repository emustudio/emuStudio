/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.emulib.io.cpmfs.CpmFileSystem;
import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.io.cpmfs.DriveIO;

import java.io.IOException;
import java.nio.channels.FileChannel;

/**
 * Runs operations with CP/M files on the image of a drive. The caller holds the lock of the controller.
 */
final class MountedCpm {

    static <T> T access(CpmFormat format, FileChannel image, boolean write, DriveController.CpmOperation<T> operation)
            throws IOException {
        if (image.size() != format.imageSize()) {
            throw new IOException("Size of the image is not " + format.imageSize() + " bytes, as format " + format.id + " needs");
        }
        try (DriveIO driveIO = DriveIO.forMountedImage(format, image)) {
            CpmFileSystem fileSystem = new CpmFileSystem(driveIO);
            fileSystem.validateDirectory();
            T result = operation.run(fileSystem);
            if (write) {
                driveIO.commit();
            }
            return result;
        }
    }

    private MountedCpm() {
    }
}
