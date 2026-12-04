/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdrive;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.pcdrive.api.DiskContext;
import net.emustudio.plugins.device.pcdrive.api.DiskGeometry;
import net.emustudio.plugins.device.pcdrive.gui.DiskStatusDialog;
import net.emustudio.plugins.device.pcdrive.gui.SettingsDialog;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "Raw PC disk drive",
        description = "Mounts a sector-linear 512-byte disk image for a connected PC disk controller.")
public final class DeviceImpl extends AbstractPlugin implements Device, DiskContext {
    private static final System.Logger LOG = System.getLogger(DeviceImpl.class.getName());
    private DiskImage media;
    private int sectors, position;
    private boolean readOnly, floppy;
    private long generation;
    private Path mountedPath;
    private DiskStatusDialog status;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, this, DiskContext.class);
        api.getContextPool().register(id, this, DeviceContext.class);
    }

    @Override public void initialize() throws PluginInitializationException {
        String kind = settings.getString("kind").orElse("floppy");
        if (!kind.equals("floppy") && !kind.equals("fixed")) throw new PluginInitializationException("kind must be floppy or fixed");
        floppy = kind.equals("floppy");
        sectors = settings.getInt("sectors").orElse((floppy ? DiskGeometry.FLOPPY_360 : DiskGeometry.XEBEC_10).sectors());
        readOnly = settings.getBoolean("readOnly").orElse(floppy);
        String filename = settings.getString("imageFileName").orElse("");
        try {
            validateCapacity(sectors);
            if (!filename.isBlank()) changeMedia(Path.of(filename), sectors, readOnly);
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
        position = 0;
        readOnly = protect;
    }

    private void selectMedia(Path image, DiskGeometry geometry, boolean protect) throws IOException {
        changeMedia(image, geometry.sectors(), protect);
        settings.set("imageFileName", mountedImage());
        settings.set("sectors", geometry.sectors());
        settings.set("readOnly", protect);
    }

    @Override public synchronized void reset() { position = 0; }

    @Override public synchronized int sectors() { return sectors; }
    @Override public synchronized boolean isMounted() { return media != null; }
    @Override public synchronized boolean isReadOnly() { return readOnly; }
    @Override public synchronized long generation() { return generation; }
    @Override public synchronized String mountedImage() { return mountedPath == null ? "" : mountedPath.toString(); }

    @Override public synchronized void read(long generation, int sector, byte[] data) throws IOException {
        requireMedia(generation);
        media.read(sector, data);
        position = sector + (data.length + SECTOR_BYTES - 1) / SECTOR_BYTES;
    }

    @Override public synchronized void write(long generation, int sector, byte[] data, int length) throws IOException {
        requireMedia(generation);
        if (readOnly) throw new IOException("Disk is write-protected");
        media.write(sector, data, length);
        position = sector + (length + SECTOR_BYTES - 1) / SECTOR_BYTES;
    }

    private void requireMedia(long generation) throws IOException {
        if (media == null || this.generation != generation) throw new IOException("Drive media has changed or is absent");
    }

    /** Reads one 512-byte sector at the current position and advances to the next sector. */
    @Override public synchronized byte[] readData() {
        byte[] sector = new byte[SECTOR_BYTES];
        try { read(generation, position, sector); }
        catch (IOException error) { throw new UncheckedIOException(error); }
        return sector;
    }

    /** Writes one 512-byte sector at the current position and advances to the next sector. */
    @Override public synchronized void writeData(byte[] data) {
        if (data.length != SECTOR_BYTES) throw new IllegalArgumentException("Expected one 512-byte sector");
        try { write(generation, position, data, data.length); }
        catch (IOException error) { throw new UncheckedIOException(error); }
    }

    @Override public Class<byte[]> getDataType() { return byte[].class; }
    @Override public boolean isAutomationSupported() { return true; }
    @Override public boolean isGuiSupported() { return applicationApi.getGUI() != null; }
    @Override public boolean isShowSettingsSupported() { return isGuiSupported(); }

    @Override public void showGUI(JFrame parent) {
        if (parent == null || !isGuiSupported()) return;
        if (status == null) status = new DiskStatusDialog(parent, getTitle(), applicationApi.getGUI(), this::snapshot);
        status.setVisible(true);
    }

    private synchronized String snapshot() {
        DiskGeometry geometry = DiskGeometry.find(floppy, sectors).orElseThrow();
        return String.format("Disk size      %s%nGeometry       %d cyl × %d heads × %d sectors%n"
                        + "Image access   %s%nNext sector    %d%n%nMounted image%n%s",
                geometry, geometry.cylinders(), geometry.heads(), geometry.sectorsPerTrack(),
                mountedPath == null ? "—" : readOnly ? "Write-protected" : "Writable", position,
                mountedPath == null ? "No image mounted" : mountedPath);
    }

    @Override public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        new SettingsDialog(parent, applicationApi.getGUI(), applicationApi.getDialogs(), this, floppy,
                this::selectMedia).setVisible(true);
    }

    @Override public String getTitle() {
        return floppy ? "PC floppy drive" : "PC fixed disk";
    }

    @Override public synchronized void destroy() {
        DiskStatusDialog window = status;
        status = null;
        if (window != null) SwingUtilities.invokeLater(window::dispose);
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
