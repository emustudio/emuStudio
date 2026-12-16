/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.PluginInitializationException;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.util.Objects;

import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

/**
 * Drive with a raw, sector-linear image. The image stays locked while mounted, and completed writes are forced to disk.
 * Drive A: uses unsuffixed settings keys; drives B: to D: append their letter.
 */
final class DiskDrive implements AutoCloseable {
    static final int SECTOR_BYTES = 512;
    private static final System.Logger LOG = System.getLogger(DiskDrive.class.getName());

    final String name;
    private final PluginSettings settings;
    private final String settingsSuffix;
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
        settingsSuffix = index == 0 ? "" : String.valueOf(letter);
    }

    private static FileChannel open(Path path, DiskGeometry geometry, boolean readOnly) throws IOException {
        FileChannel channel = readOnly ? FileChannel.open(path, READ) : FileChannel.open(path, READ, WRITE);
        try {
            // Closing the channel releases the lock.
            if (channel.tryLock(0, Long.MAX_VALUE, readOnly) == null)
                throw new IOException("Image already mounted: " + path);
            long bytes = (long) geometry.sectors * SECTOR_BYTES;
            if (channel.size() != bytes) throw new IOException(path + " must contain exactly " + bytes + " bytes");
            return channel;
        } catch (IOException | RuntimeException failure) {
            try {
                channel.close();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    void initialize() throws PluginInitializationException {
        int sectors = settings.getInt("sectors" + settingsSuffix).orElse(DiskGeometry.FLOPPY_360.sectors);
        boolean protect = settings.getBoolean("readOnly" + settingsSuffix).orElse(true);
        String filename = settings.getString("imageFileName" + settingsSuffix).orElse("");
        try {
            DiskGeometry configured = DiskGeometry.find(sectors).orElseThrow(() ->
                    new IllegalArgumentException("Unsupported disk geometry: " + sectors + " sectors"));
            mount(filename.isBlank() ? null : Path.of(filename), configured, protect);
        } catch (IOException | RuntimeException error) {
            throw new PluginInitializationException("Cannot configure drive " + name + " " + error.getMessage(), error);
        }
    }

    /**
     * Mounts the image, or unmounts with {@code null}, and saves the choice to plugin settings.
     */
    synchronized void selectMedia(Path file, DiskGeometry geometry, boolean protect) throws IOException {
        mount(file, geometry, protect);
        settings.set("imageFileName" + settingsSuffix, mountedImage());
        settings.set("sectors" + settingsSuffix, geometry.sectors);
        settings.set("readOnly" + settingsSuffix, protect);
    }

    private synchronized void mount(Path file, DiskGeometry newGeometry, boolean protect) throws IOException {
        Path target = file == null ? null : file.toAbsolutePath().normalize();
        if (Objects.equals(target, path) && newGeometry == geometry && protect == readOnly) return;
        FileChannel next;
        if (target != null && target.equals(path)) {
            unmount(); // Release the lock so the same file can be reopened; restore it if that fails.
            try {
                next = open(target, newGeometry, protect);
            } catch (IOException | RuntimeException failure) {
                try {
                    image = open(target, geometry, readOnly);
                    path = target;
                } catch (IOException | RuntimeException recovery) {
                    failure.addSuppressed(recovery);
                }
                throw failure;
            }
        } else {
            next = target == null ? null : open(target, newGeometry, protect);
            unmount();
        }
        image = next;
        path = target;
        geometry = newGeometry;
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

    synchronized String mountedImage() {
        return path == null ? "" : path.toString();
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
            LOG.log(System.Logger.Level.ERROR, "Cannot close floppy image", failure);
        }
    }
}
