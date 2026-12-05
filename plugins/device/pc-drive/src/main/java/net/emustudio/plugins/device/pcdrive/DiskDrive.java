/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdrive;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.plugins.device.pcdrive.api.DiskContext;
import net.emustudio.plugins.device.pcdrive.api.DiskGeometry;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Raw disk media shared by the floppy device and the fixed drive. */
public final class DiskDrive implements DiskContext, AutoCloseable {
    private static final System.Logger LOG = System.getLogger(DiskDrive.class.getName());
    private final boolean floppy;
    private final PluginSettings settings;
    private DiskImage media;
    private int sectors, nextSector;
    private boolean readOnly;
    private long generation;
    private Path mountedPath;

    public DiskDrive(boolean floppy, PluginSettings settings) {
        this.floppy = floppy;
        this.settings = settings;
    }

    public void initialize() throws PluginInitializationException {
        int capacity = settings.getInt("sectors").orElse((floppy ? DiskGeometry.FLOPPY_360 : DiskGeometry.XEBEC_10).sectors());
        boolean protect = settings.getBoolean("readOnly").orElse(floppy);
        String filename = settings.getString("imageFileName").orElse("");
        try {
            changeMedia(filename.isBlank() ? null : Path.of(filename), capacity, protect);
        } catch (IOException | RuntimeException error) {
            throw new PluginInitializationException("Cannot configure PC disk: " + error.getMessage(), error);
        }
    }

    private void validateCapacity(int capacity) {
        if (DiskGeometry.find(floppy, capacity).isEmpty()) throw new IllegalArgumentException("Unsupported disk geometry: " + capacity + " sectors");
    }

    private synchronized void changeMedia(Path path, int capacity, boolean protect) throws IOException {
        validateCapacity(capacity);
        Path nextPath = path == null ? null : path.toAbsolutePath().normalize();
        if (java.util.Objects.equals(nextPath, mountedPath) && readOnly == protect && sectors == capacity) return;
        DiskImage next;
        if (nextPath != null && nextPath.equals(mountedPath)) {
            int oldSize = sectors;
            boolean oldProtection = readOnly;
            closeMedia();
            try {
                next = DiskImage.open(nextPath, capacity * SECTOR_BYTES, protect);
            } catch (IOException | RuntimeException failure) {
                try { media = DiskImage.open(nextPath, oldSize * SECTOR_BYTES, oldProtection); mountedPath = nextPath; }
                catch (IOException | RuntimeException recovery) { failure.addSuppressed(recovery); }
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
        settings.set("imageFileName", mountedImage());
        settings.set("sectors", geometry.sectors());
        settings.set("readOnly", protect);
    }

    public synchronized void reset() { nextSector = 0; }

    public List<DiskGeometry> layouts() { return DiskGeometry.layouts(floppy); }
    public synchronized DiskGeometry geometry() { return DiskGeometry.find(floppy, sectors).orElseThrow(); }

    @Override public synchronized int sectors() { return sectors; }
    @Override public synchronized boolean isMounted() { return media != null; }
    @Override public synchronized boolean isReadOnly() { return readOnly; }
    @Override public synchronized long generation() { return generation; }
    @Override public synchronized String mountedImage() { return mountedPath == null ? "" : mountedPath.toString(); }

    @Override public synchronized void read(long generation, int sector, byte[] data) throws IOException {
        requireMedia(generation);
        media.read(sector, data);
        nextSector = sector + (data.length + SECTOR_BYTES - 1) / SECTOR_BYTES;
    }

    @Override public synchronized void write(long generation, int sector, byte[] data, int length) throws IOException {
        requireMedia(generation);
        if (readOnly) throw new IOException("Disk is write-protected");
        media.write(sector, data, length);
        nextSector = sector + (length + SECTOR_BYTES - 1) / SECTOR_BYTES;
    }

    private void requireMedia(long generation) throws IOException {
        if (media == null || this.generation != generation) throw new IOException("Drive media has changed or is absent");
    }

    public synchronized String snapshot() {
        DiskGeometry geometry = geometry();
        return String.format("Disk size      %s%nGeometry       %d cyl × %d heads × %d sectors%n"
                        + "Image access   %s%nNext sector    %d%n%nMounted image%n%s",
                geometry, geometry.cylinders(), geometry.heads(), geometry.sectorsPerTrack(),
                mountedPath == null ? "—" : readOnly ? "Write-protected" : "Writable", nextSector,
                mountedPath == null ? "No image mounted" : mountedPath);
    }

    @Override public synchronized void close() {
        closeMedia();
    }

    private void closeMedia() {
        DiskImage closing = media;
        media = null;
        mountedPath = null;
        generation++;
        if (closing != null) {
            try { closing.close(); }
            catch (IOException failure) { LOG.log(System.Logger.Level.ERROR, "Cannot close PC disk image", failure); }
        }
    }
}
