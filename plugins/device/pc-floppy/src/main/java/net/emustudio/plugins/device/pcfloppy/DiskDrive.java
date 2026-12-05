/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.PluginInitializationException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/** Raw image mounted in a floppy drive. */
public final class DiskDrive implements AutoCloseable {
    public static final int SECTOR_BYTES = 512;
    private static final System.Logger LOG = System.getLogger(DiskDrive.class.getName());
    private final PluginSettings settings;
    private final String settingsSuffix;
    private DiskImage media;
    private int sectors, nextSector;
    private boolean readOnly;
    private long generation;
    private Path mountedPath;

    DiskDrive(PluginSettings settings, String settingsSuffix) {
        this.settings = settings;
        this.settingsSuffix = settingsSuffix;
    }

    public void initialize() throws PluginInitializationException {
        int capacity = settings.getInt("sectors" + settingsSuffix)
                .orElse(DiskGeometry.FLOPPY_360.sectors());
        boolean protect = settings.getBoolean("readOnly" + settingsSuffix).orElse(true);
        String filename = settings.getString("imageFileName" + settingsSuffix).orElse("");
        try {
            changeMedia(filename.isBlank() ? null : Path.of(filename), capacity, protect);
        } catch (IOException | RuntimeException error) {
            throw new PluginInitializationException("Cannot configure PC disk: " + error.getMessage(), error);
        }
    }

    private synchronized void changeMedia(Path path, int capacity, boolean protect) throws IOException {
        DiskGeometry.find(capacity).orElseThrow(() ->
                new IllegalArgumentException("Unsupported disk geometry: " + capacity + " sectors"));
        Path nextPath = path == null ? null : path.toAbsolutePath().normalize();
        if (Objects.equals(nextPath, mountedPath) && readOnly == protect && sectors == capacity) return;
        DiskImage next;
        if (nextPath != null && nextPath.equals(mountedPath)) {
            int oldSize = sectors;
            boolean oldProtection = readOnly;
            closeMedia();
            try {
                next = DiskImage.open(nextPath, capacity * SECTOR_BYTES, protect);
            } catch (IOException | RuntimeException failure) {
                try {
                    media = DiskImage.open(nextPath, oldSize * SECTOR_BYTES, oldProtection);
                    mountedPath = nextPath;
                } catch (IOException | RuntimeException recovery) {
                    failure.addSuppressed(recovery);
                }
                throw failure;
            }
        } else {
            next = nextPath == null ? null : DiskImage.open(nextPath, capacity * SECTOR_BYTES, protect);
            closeMedia();
        }
        media = next;
        mountedPath = nextPath;
        sectors = capacity;
        nextSector = 0;
        readOnly = protect;
    }

    public synchronized void selectMedia(Path image, DiskGeometry geometry, boolean protect) throws IOException {
        changeMedia(image, geometry.sectors(), protect);
        settings.set("imageFileName" + settingsSuffix, mountedImage());
        settings.set("sectors" + settingsSuffix, geometry.sectors());
        settings.set("readOnly" + settingsSuffix, protect);
    }

    public synchronized void reset() {
        nextSector = 0;
    }

    public synchronized DiskGeometry geometry() {
        return DiskGeometry.find(sectors).orElseThrow();
    }

    public synchronized int nextSector() {
        return nextSector;
    }

    public synchronized boolean isMounted() {
        return media != null;
    }

    public synchronized boolean isReadOnly() {
        return readOnly;
    }

    public synchronized long generation() {
        return generation;
    }

    public synchronized String mountedImage() {
        return mountedPath == null ? "" : mountedPath.toString();
    }

    public synchronized void read(long generation, int sector, byte[] data) throws IOException {
        requireMedia(generation);
        media.read(sector, data);
        nextSector = sector + (data.length + SECTOR_BYTES - 1) / SECTOR_BYTES;
    }

    public synchronized void write(long generation, int sector, byte[] data, int length) throws IOException {
        requireMedia(generation);
        if (readOnly) throw new IOException("Disk is write-protected");
        media.write(sector, data, length);
        nextSector = sector + (length + SECTOR_BYTES - 1) / SECTOR_BYTES;
    }

    private void requireMedia(long generation) throws IOException {
        if (media == null || this.generation != generation)
            throw new IOException("Drive media has changed or is absent");
    }

    @Override
    public synchronized void close() {
        closeMedia();
    }

    private void closeMedia() {
        DiskImage closing = media;
        media = null;
        mountedPath = null;
        generation++;
        if (closing != null) {
            try {
                closing.close();
            } catch (IOException failure) {
                LOG.log(System.Logger.Level.ERROR, "Cannot close PC disk image", failure);
            }
        }
    }
}
