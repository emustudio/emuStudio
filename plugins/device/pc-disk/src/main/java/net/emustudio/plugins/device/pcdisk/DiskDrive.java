/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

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
 * Xebec drive with a sector-linear raw image. The image stays locked while mounted, and completed writes are
 * forced to disk. Each media change increments the generation, so transfers started on older media fail.
 */
final class DiskDrive {
    static final int SECTOR_BYTES = 512;
    private static final System.Logger LOG = System.getLogger(DiskDrive.class.getName());

    final String name;
    private final PluginSettings settings;
    private final String settingsSuffix;
    private FileChannel image;
    private Path mountedPath;
    private DiskGeometry geometry = DiskGeometry.XEBEC_10;
    private boolean readOnly;
    private long generation;
    private int cylinder, head, sector, nextSector;

    DiskDrive(PluginSettings settings, int index) {
        this.settings = settings;
        name = "Drive " + index;
        settingsSuffix = index == 0 ? "" : Integer.toString(index);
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
        int sectors = settings.getInt("sectors" + settingsSuffix).orElse(DiskGeometry.XEBEC_10.sectors);
        boolean protect = settings.getBoolean("readOnly" + settingsSuffix).orElse(false);
        String filename = configuredImage();
        try {
            DiskGeometry configured = DiskGeometry.find(sectors).orElseThrow(() ->
                    new IllegalArgumentException("Unsupported disk geometry: " + sectors + " sectors"));
            mount(filename.isBlank() ? null : Path.of(filename), configured, protect);
        } catch (IOException | RuntimeException error) {
            throw new PluginInitializationException("Cannot configure PC disk: " + error.getMessage(), error);
        }
    }

    String configuredImage() {
        return settings.getString("imageFileName" + settingsSuffix).orElse("");
    }

    synchronized void selectMedia(Path path, DiskGeometry geometry, boolean protect) throws IOException {
        mount(path, geometry, protect);
        settings.set("imageFileName" + settingsSuffix, mountedImage());
        settings.set("sectors" + settingsSuffix, geometry.sectors);
        settings.set("readOnly" + settingsSuffix, protect);
    }

    private synchronized void mount(Path path, DiskGeometry nextGeometry, boolean protect) throws IOException {
        Path nextPath = path == null ? null : path.toAbsolutePath().normalize();
        boolean sameImage = Objects.equals(nextPath, mountedPath);
        if (sameImage && geometry == nextGeometry && readOnly == protect) return;
        FileChannel next;
        if (nextPath != null && sameImage) {
            // The lock must be released before reopening; on failure, try to restore the previous mount.
            DiskGeometry oldGeometry = geometry;
            boolean oldProtection = readOnly;
            closeImage();
            try {
                next = open(nextPath, nextGeometry, protect);
            } catch (IOException | RuntimeException failure) {
                try {
                    image = open(nextPath, oldGeometry, oldProtection);
                    mountedPath = nextPath;
                } catch (IOException | RuntimeException recovery) {
                    failure.addSuppressed(recovery);
                }
                throw failure;
            }
        } else {
            next = nextPath == null ? null : open(nextPath, nextGeometry, protect);
            closeImage();
        }
        image = next;
        mountedPath = nextPath;
        geometry = nextGeometry;
        readOnly = protect;
        nextSector = 0;
    }

    synchronized void read(long generation, int sector, byte[] data) throws IOException {
        requireImage(generation);
        ByteBuffer buffer = ByteBuffer.wrap(data);
        long offset = (long) sector * SECTOR_BYTES;
        while (buffer.hasRemaining()) {
            if (image.read(buffer, offset + buffer.position()) < 0)
                throw new EOFException("Disk image ended during sector read");
        }
        nextSector = sector + data.length / SECTOR_BYTES;
    }

    synchronized void write(long generation, int sector, byte[] data) throws IOException {
        requireImage(generation);
        if (readOnly) throw new IOException("Disk is write-protected");
        ByteBuffer buffer = ByteBuffer.wrap(data);
        long offset = (long) sector * SECTOR_BYTES;
        if (offset + data.length > image.size()) throw new EOFException("Disk write exceeds image geometry");
        while (buffer.hasRemaining()) image.write(buffer, offset + buffer.position());
        image.force(false);
        nextSector = sector + data.length / SECTOR_BYTES;
    }

    private void requireImage(long generation) throws IOException {
        if (image == null || this.generation != generation)
            throw new IOException("Drive media has changed or is absent");
    }

    synchronized void seek(int cylinder, int head, int sector) {
        this.cylinder = cylinder;
        this.head = head;
        this.sector = sector;
    }

    synchronized void reset() {
        nextSector = 0;
    }

    synchronized int cylinder() {
        return cylinder;
    }

    synchronized int head() {
        return head;
    }

    synchronized int sector() {
        return sector;
    }

    synchronized int nextSector() {
        return nextSector;
    }

    synchronized DiskGeometry geometry() {
        return geometry;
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
        return mountedPath == null ? "" : mountedPath.toString();
    }

    synchronized void close() {
        closeImage();
    }

    private void closeImage() {
        FileChannel closing = image;
        image = null;
        mountedPath = null;
        generation++;
        if (closing == null) return;
        try {
            closing.close();
        } catch (IOException failure) {
            LOG.log(System.Logger.Level.ERROR, "Cannot close PC disk image", failure);
        }
    }
}
