/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.PluginInitializationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Path;
import java.util.Objects;

import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

/**
 * Drive with a raw, sector-linear image. The image stays locked while mounted, and completed writes are forced to disk.
 */
final class DiskDrive implements AutoCloseable {
    static final int SECTOR_BYTES = 512;
    private static final Logger LOGGER = LoggerFactory.getLogger(DiskDrive.class);

    final String name;
    private final PluginSettings settings;
    private final String imageSetting;
    private final String readOnlySetting;
    private FileChannel image;
    private Path path;
    private DiskGeometry geometry = DiskGeometry.FLOPPY_360;
    private boolean readOnly = true;
    private int nextSector;
    private long generation;

    DiskDrive(PluginSettings settings, int index) {
        char letter = (char) ('A' + index);
        this.settings = settings;
        name = letter + ":";
        String suffix = "_" + Character.toLowerCase(letter);
        imageSetting = "image" + suffix;
        readOnlySetting = "read_only" + suffix;
    }

    private static FileChannel open(Path path, boolean readOnly) throws IOException {
        FileChannel channel = readOnly ? FileChannel.open(path, READ) : FileChannel.open(path, READ, WRITE);
        try {
            // Closing the channel releases the lock.
            if (channel.tryLock(0, Long.MAX_VALUE, readOnly) == null) {
                throw new IOException("Image already mounted: " + path);
            }
            return channel;
        } catch (OverlappingFileLockException e) {
            throw closed(channel, new IOException("Image already mounted: " + path, e));
        } catch (IOException | RuntimeException e) {
            closed(channel, e);
            throw e;
        }
    }

    private static <E extends Exception> E closed(FileChannel channel, E failure) {
        try {
            channel.close();
        } catch (IOException e) {
            failure.addSuppressed(e);
        }
        return failure;
    }

    // Every supported capacity belongs to one geometry
    private static DiskGeometry findGeometry(Path path, FileChannel image) throws IOException {
        return DiskGeometry.findByCapacity(image.size()).orElseThrow(
                () -> new IOException(path + " must contain exactly 160, 180, 320 or 360 KiB"));
    }

    void initialize() throws PluginInitializationException {
        try {
            mount(settings.getPath(imageSetting).map(DeviceImpl::inMedia).orElse(null),
                    settings.getBoolean(readOnlySetting).orElse(true));
        } catch (IOException | RuntimeException e) {
            throw new PluginInitializationException(imageSetting + ": " + e.getMessage(), e);
        }
    }

    /**
     * Mounts the image, or unmounts with {@code null}, and saves the choice to plugin settings.
     */
    synchronized void selectMedia(Path file, boolean protect) throws IOException {
        mount(file, protect);
        if (file == null) {
            settings.remove(imageSetting);
        } else {
            settings.set(imageSetting, path);
        }
        settings.set(readOnlySetting, protect);
    }

    private synchronized void mount(Path file, boolean protect) throws IOException {
        Path target = file == null ? null : file.toAbsolutePath().normalize();
        if (Objects.equals(target, path) && protect == readOnly) {
            return;
        }
        boolean remount = target != null && target.equals(path);
        if (remount) {
            unmount(); // Release the lock so the same file can be reopened; restore it if that fails.
        }
        FileChannel next = null;
        DiskGeometry nextGeometry = geometry;
        try {
            if (target != null) {
                next = open(target, protect);
                nextGeometry = findGeometry(target, next);
            }
        } catch (IOException | RuntimeException failure) {
            if (next != null) {
                closed(next, failure);
            }
            if (remount) {
                try {
                    image = open(target, readOnly);
                    path = target;
                } catch (IOException | RuntimeException recovery) {
                    failure.addSuppressed(recovery);
                }
            }
            throw failure;
        }
        unmount();
        image = next;
        path = target;
        geometry = nextGeometry;
        readOnly = protect;
        nextSector = 0;
    }

    synchronized void reset() {
        nextSector = 0;
    }

    synchronized DiskGeometry geometry() {
        return geometry;
    }

    synchronized int nextSector() {
        return nextSector;
    }

    synchronized boolean isMounted() {
        return image != null;
    }

    synchronized boolean isReadOnly() {
        return readOnly;
    }

    synchronized long generation() {
        return generation;
    }

    /**
     * @return mounted image, or null if there is none
     */
    synchronized Path mountedImage() {
        return path;
    }

    synchronized void read(long generation, int sector, byte[] data) throws IOException {
        requireMedia(generation);
        ByteBuffer buffer = ByteBuffer.wrap(data);
        long offset = (long) sector * SECTOR_BYTES;
        while (buffer.hasRemaining()) {
            if (image.read(buffer, offset + buffer.position()) < 0)
                throw new EOFException("Disk image ended during sector read");
        }
        nextSector = sector + (data.length + SECTOR_BYTES - 1) / SECTOR_BYTES;
    }

    synchronized void write(long generation, int sector, byte[] data, int length) throws IOException {
        requireMedia(generation);
        if (readOnly) throw new IOException("Disk is write-protected");
        long offset = (long) sector * SECTOR_BYTES;
        if (offset + length > image.size()) throw new EOFException("Disk write exceeds image geometry");
        ByteBuffer buffer = ByteBuffer.wrap(data, 0, length);
        while (buffer.hasRemaining()) image.write(buffer, offset + buffer.position());
        image.force(false);
        nextSector = sector + (length + SECTOR_BYTES - 1) / SECTOR_BYTES;
    }

    private void requireMedia(long generation) throws IOException {
        if (image == null || this.generation != generation)
            throw new IOException("Drive media has changed or is absent");
    }

    @Override
    public synchronized void close() {
        unmount();
    }

    private void unmount() {
        FileChannel closing = image;
        image = null;
        path = null;
        generation++;
        if (closing == null) return;
        try {
            closing.close();
        } catch (IOException failure) {
            LOGGER.error("Cannot close floppy image", failure);
        }
    }
}
