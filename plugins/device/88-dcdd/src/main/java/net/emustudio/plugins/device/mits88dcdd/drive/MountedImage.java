/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.drive;

import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmFileSystem;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmFormat;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.DriveIO;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

/** A drive's open image. Replacing the mount or its format invalidates existing file selections. */
public final class MountedImage {
    public final Path path;
    public final String format;
    public final boolean readOnly;
    public final long size;
    final FileChannel channel;
    private final Object fileKey;
    private final int sectorSize;
    private final int sectorsPerTrack;

    private MountedImage(Path path, String format, boolean readOnly, long size, FileChannel channel, Object fileKey,
                         int sectorSize, int sectorsPerTrack) {
        this.path = path;
        this.format = format;
        this.readOnly = readOnly;
        this.size = size;
        this.channel = channel;
        this.fileKey = fileKey;
        this.sectorSize = sectorSize;
        this.sectorsPerTrack = sectorsPerTrack;
    }

    static MountedImage open(Path path, String format, boolean readOnly, int sectorSize, int sectorsPerTrack)
            throws IOException {
        if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
            throw new FileNotFoundException("Image file is not readable or does not exist");
        }
        Object fileKey = Files.readAttributes(path, BasicFileAttributes.class).fileKey();
        FileChannel opened;
        boolean effectiveReadOnly = readOnly || !Files.isWritable(path);
        if (effectiveReadOnly) {
            opened = FileChannel.open(path, READ);
        } else {
            try {
                opened = FileChannel.open(path, READ, WRITE);
            } catch (AccessDeniedException denied) {
                opened = FileChannel.open(path, READ);
                effectiveReadOnly = true;
            }
        }
        try {
            return new MountedImage(path, format, effectiveReadOnly, opened.size(), opened, fileKey,
                    sectorSize, sectorsPerTrack);
        } catch (IOException | RuntimeException failure) {
            try {
                opened.close();
            } catch (IOException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    MountedImage withFormat(String format) {
        return new MountedImage(path, format, readOnly, size, channel, fileKey, sectorSize, sectorsPerTrack);
    }

    public boolean matches(CpmFormat cpmFormat) {
        return cpmFormat.id.equals(format) && sectorSize == cpmFormat.sectorSize
                && sectorsPerTrack == cpmFormat.dpb.driveSpt;
    }

    <T> T accessCpm(CpmFormat cpmFormat, boolean write, Drive.CpmOperation<T> operation) throws IOException {
        if (write && (readOnly || !Files.isWritable(path))) throw new IOException("Drive image is write-protected");
        if (!Files.isRegularFile(path) || (fileKey != null
                && !fileKey.equals(Files.readAttributes(path, BasicFileAttributes.class).fileKey()))) {
            throw new IOException("Drive image has changed");
        }
        if (!matches(cpmFormat) || !cpmFormat.hasDirectory(channel.size())) {
            throw new IOException("Drive image does not match the selected CP/M format");
        }
        DriveIO io = DriveIO.forMountedImage(cpmFormat, channel);
        T result = operation.apply(new CpmFileSystem(io));
        if (write) io.commit();
        return result;
    }
}
