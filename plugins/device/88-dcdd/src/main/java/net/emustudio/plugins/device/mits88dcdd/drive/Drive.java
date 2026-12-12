/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.drive;

import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88dcdd.DiskSettings;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmFileSystem;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmFormat;
import javax.annotation.concurrent.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;

/**
 * Performs disk operations on single drive.
 */
@ThreadSafe
public class Drive {
    public static final byte DEAD_DRIVE = (byte) 0b11100111;
    public static final byte SECTOR0 = (byte) 0b11000001;
    private static final Logger LOGGER = LoggerFactory.getLogger(Drive.class);
    private static final byte ALIVE_DRIVE = (byte) 0b11100101;
    private static final byte MASK_TRACK0 = (byte) 0b10111111;
    private static final byte MASK_HEAD_LOAD = (byte) 0b11111011;
    private static final byte MASK_DATA_AVAILABLE = 0b01111111;

    private final static Map<Integer, Byte> RST_MAP = Map.of(
            0, (byte) 0xC7,
            1, (byte) 0xCF,
            2, (byte) 0xD7,
            3, (byte) 0xDF,
            4, (byte) 0xE7,
            5, (byte) 0xEF,
            6, (byte) 0xF7,
            7, (byte) 0xFF
    );

    private final int driveIndex;
    private final Context8080 cpu;
    private final byte[] rstInterrupt;
    private final ReadWriteLock positionLock = new ReentrantReadWriteLock();
    private final List<DriveListener> listeners = new CopyOnWriteArrayList<>();
    private final List<Runnable> mediaListeners = new CopyOnWriteArrayList<>();
    private final ByteBuffer byteBuffer = ByteBuffer.allocateDirect(1);
    private volatile boolean interruptsSupported;
    private int track;
    private int sector;
    private int sectorOffset;
    private int writeBytesRemaining;
    private DiskSettings.DriveSettings driveSettings = DiskSettings.DriveSettings.DEFAULT;
    private volatile MountedImage mountedImage;
    private boolean selected = false;
    private boolean sectorTrue = true; // SR0 alternation
    private boolean signalInterrupts = false;

    /*
       7   6   5   4   3   2   1   0
     +---+---+---+---+---+---+---+---+
     | R | Z | I | X | X | H | M | W |
     +---+---+---+---+---+---+---+---+

     W - When 0, write circuit ready to write another byte.
     M - When 0, head movement is allowed
     H - When 0, indicates head is loaded for read/write
     X - not used (will be 0)
     I - When 0, indicates interrupts enabled
     Z - When 0, indicates head is on track 0
     R - When 0, indicates that read circuit has new byte to read
     */
    private byte port1status = DEAD_DRIVE;
    /*
    +---+---+---+---+---+---+---+---+
    | X | X |  Sector Number    | T |
    +---+---+---+---+---+---+---+---+

    X = Not used
    Sector number = binary of the sector number currently under the head, 0-31.
    T = Sector True, is a 0 when the sector is positioned to read or write.
     */
    private byte port2status = SECTOR0;

    public Drive(int driveIndex, Context8080 cpu, Supplier<Integer> interruptVector, boolean interruptsSupported) {
        this.driveIndex = driveIndex;
        this.cpu = Objects.requireNonNull(cpu);
        this.rstInterrupt = new byte[]{RST_MAP.get(interruptVector.get())};
        this.interruptsSupported = interruptsSupported;
        reset();
    }

    public void setDriveSettings(DiskSettings.DriveSettings driveSettings) {
        inWriteLock(() -> {
            this.driveSettings = Objects.requireNonNull(driveSettings);
            reset();
        });
    }

    public void addDriveListener(DriveListener listener) {
        this.listeners.add(listener);
    }

    public void addMediaListener(Runnable listener) {
        mediaListeners.add(listener);
    }

    public DriveParameters getDriveParameters() {
        return inReadLock(
                () -> new DriveParameters(port1status, port2status, track, sector, getOffset(),
                        mountedImage == null ? null : mountedImage.path)
        );
    }

    public void setInterruptsSupported(boolean interruptsSupported) {
        this.interruptsSupported = interruptsSupported;
    }

    public boolean isSelected() {
        return inReadLock(() -> selected);
    }

    public void select() {
        boolean didSelect = inWriteLock(() -> {
            if (mountedImage == null) return false;
            selectInternal();
            return true;
        });
        if (didSelect) {
            notifyDiskSelected();
            notifyParamsChanged();
        } else {
            LOGGER.warn("[drive={}] Could not select drive; image is not mounted", driveIndex);
        }
    }

    private void selectInternal() {
        inWriteLock(() -> {
            selected = true;
            writeBytesRemaining = 0;
            port1status = ALIVE_DRIVE;
            port2status = SECTOR0;
            sector = 0;
            sectorOffset = driveSettings.sectorSize;
            if (track == 0) {
                port1status &= MASK_TRACK0;
            }
        });
    }

    public void deselect() {
        deselectInternal();
        notifyDiskSelected();
        notifyParamsChanged();
    }

    private void deselectInternal() {
        inWriteLock(() -> {
            selected = false;
            writeBytesRemaining = 0;
            port1status = DEAD_DRIVE;
        });
    }

    public void mount(Path imagePath) throws IOException {
        mount(imagePath, null, false);
    }

    public void mount(Path imagePath, String format, boolean readOnly) throws IOException {
        boolean wasSelected;
        positionLock.writeLock().lock();
        try {
            MountedImage next = MountedImage.open(imagePath, format, readOnly,
                    driveSettings.sectorSize, driveSettings.sectorsPerTrack);
            wasSelected = closeImage();
            mountedImage = next;
        } finally {
            positionLock.writeLock().unlock();
        }
        if (wasSelected) notifyDeselected();
        notifyMediaChanged();
    }

    public MountedImage getMountedImage() {
        return mountedImage;
    }

    public boolean isMounted() {
        return mountedImage != null;
    }

    public void setCpmFormat(Path imagePath, String format) {
        boolean changed = inWriteLock(() -> {
            MountedImage image = mountedImage;
            if (image == null || !image.path.toAbsolutePath().normalize().equals(imagePath.toAbsolutePath().normalize())
                    || Objects.equals(format, image.format)) return false;
            mountedImage = image.withFormat(format);
            return true;
        });
        if (changed) notifyMediaChanged();
    }

    public void umount() {
        boolean wasSelected = inWriteLock(this::closeImage);
        if (wasSelected) notifyDeselected();
        notifyMediaChanged();
    }

    private void notifyDeselected() {
        notifyDiskSelected();
        notifyParamsChanged();
    }

    private boolean closeImage() {
        MountedImage removed = mountedImage;
        boolean wasSelected = selected;
        deselectInternal();
        mountedImage = null;
        if (removed != null) {
            try {
                removed.channel.close();
            } catch (IOException failure) {
                LOGGER.error("[drive={}] Could not un-mount disk image", driveIndex, failure);
            }
        }
        return wasSelected;
    }

    private void notifyMediaChanged() {
        mediaListeners.forEach(Runnable::run);
    }

    public boolean isGuestWriteInProgress() {
        return inReadLock(() -> mountedImage != null && writeBytesRemaining > 0);
    }

    public <T> T accessCpmImage(MountedImage expected, CpmFormat format, boolean write, CpmOperation<T> operation)
            throws IOException {
        positionLock.writeLock().lock();
        try {
            if (expected == null || mountedImage != expected) throw new IOException("Drive image has changed");
            if (write && isGuestWriteInProgress()) throw new IOException("Guest sector write is in progress");
            return expected.accessCpm(format, write, operation);
        } finally {
            positionLock.writeLock().unlock();
        }
    }

    @FunctionalInterface
    public interface CpmOperation<T> {
        T apply(CpmFileSystem files) throws IOException;
    }

    public byte getPort1status() {
        return inReadLock(() -> port1status);
    }

    public byte getPort2status() {
        return inReadLock(() -> {
            if (((~port1status) & (~MASK_HEAD_LOAD)) != 0) {
                return port2status;
            } else {
                return (byte) 0xFF; // When head is not loaded, real hardware returns 0xFF
            }
        });
    }

    public void writeToPort2(short val) {
        inWriteLock(() -> {
            if ((val & 0x01) != 0) {
                // Step head in
                writeBytesRemaining = 0;
                track++;
                port1status |= ~MASK_TRACK0;
                sector = 0;
                sectorOffset = driveSettings.sectorSize;
                port2status = SECTOR0;
            }
            if ((val & 0x02) != 0) {
                // Step head out
                writeBytesRemaining = 0;
                track = Math.max(0, track - 1);
                if (track == 0) {
                    port1status &= MASK_TRACK0;
                }
                sector = 0;
                sectorOffset = driveSettings.sectorSize;
                port2status = SECTOR0;
            }
            if ((val & 0x04) != 0) {
                // Head load
                port1status &= MASK_HEAD_LOAD;
                port1status &= MASK_DATA_AVAILABLE;
                port2status = (byte) ((sector << 1) & 0x3E | 0xC0);
                if (sectorOffset != 0) {
                    port2status |= 1; // SR0 = false
                }
            }
            if ((val & 0x08) != 0) {
                // Head Unload
                writeBytesRemaining = 0;
                port1status |= (~MASK_HEAD_LOAD); // turn off 'head loaded'
                port1status |= (~MASK_DATA_AVAILABLE); // turn off 'read data avail'
                sector = 0;
                sectorOffset = driveSettings.sectorSize;
                port2status = SECTOR0;
            }
            if ((val & 0x10) != 0) {
                // interrupts enable
                signalInterrupts = true;
            }
            if ((val & 0x20) != 0) {
                // interrupts disable
                signalInterrupts = false;
            }
            if ((val & 0x80) != 0) {
                // write sequence start
                writeBytesRemaining = driveSettings.sectorSize;
                sectorOffset = 0;
                port2status &= (byte) 0xFE; // SR0 = true
                port1status &= (byte) 0xFE; // enter new write data on
            }
        });
        notifyParamsChanged();
    }

    public void nextSectorIfHeadIsLoaded() {
        inWriteLock(() -> {
            if (((~port1status) & (~MASK_HEAD_LOAD)) != 0) { // head loaded?
                if (sectorTrue) {
                    writeBytesRemaining = 0;
                    sector = (byte) ((sector + 1) % driveSettings.sectorsPerTrack);
                    sectorOffset = driveSettings.sectorSize;
                    if (signalInterrupts) {
                        signalInterrupt();
                    }
                }
                port2status = (byte) (((sector << 1) & 0x3E) | 0xC0 | (sectorTrue ? 1 : 0));
                sectorTrue = !sectorTrue;
            }
        });
        notifyParamsChanged();
    }

    public void writeData(int data) {
        inWriteLock(() -> {
            if (mountedImage == null) return;
            byteBuffer.clear();
            byteBuffer.put((byte) (data & 0xFF));
            byteBuffer.flip();

            if (sectorOffset == driveSettings.sectorSize) {
                writeBytesRemaining = 0;
                port1status |= 1; // ENWD off
                port2status &= (byte) 0xFE; // SR0 = TRUE
                return;
            }

            int pos = driveSettings.sectorsPerTrack * driveSettings.sectorSize * track + driveSettings.sectorSize * sector + sectorOffset;
            try {
                if (!mountedImage.readOnly) mountedImage.channel.write(byteBuffer, pos);
            } catch (IOException ex) {
                throw new RuntimeException(ex);
            } finally {
                sectorOffset++;
                if (writeBytesRemaining > 0) writeBytesRemaining--;
                port2status |= 1;
            }
        });
        notifyParamsChanged();
    }

    public byte readData() {
        byte result = inWriteLock(() -> {
            if (mountedImage == null) return (byte) 0;
            try {
                int offset = (sectorOffset == driveSettings.sectorSize) ? 0 : sectorOffset;
                long position = (long) driveSettings.sectorsPerTrack * driveSettings.sectorSize * track
                        + (long) driveSettings.sectorSize * sector + offset;
                byteBuffer.clear();
                int bytesRead = mountedImage.channel.read(byteBuffer, position);
                if (bytesRead != byteBuffer.capacity()) {
                    throw new IOException("[drive=" + driveIndex + "] Could not read data from disk image");
                }
                byteBuffer.flip();
                return (byte) (byteBuffer.get() & 0xFF);
            } catch (IOException ex) {
                throw new RuntimeException(ex);
            } finally {
                sectorOffset = (sectorOffset == driveSettings.sectorSize) ? 1 : (sectorOffset + 1);
                if (sectorOffset == driveSettings.sectorSize) {
                    port2status &= (byte) 0xFE;
                } else {
                    port2status |= 1;
                }
            }
        });
        notifyParamsChanged();
        return result;
    }

    public int getSector() {
        return inReadLock(() -> sector);
    }

    public int getTrack() {
        return inReadLock(() -> track);
    }

    public int getOffset() {
        return inReadLock(() -> sectorOffset == driveSettings.sectorSize ? 0 : sectorOffset);
    }

    private void reset() {
        inWriteLock(() -> {
            track = 0;
            sector = 0;
            writeBytesRemaining = 0;
            sectorOffset = driveSettings.sectorSize;
            port1status = DEAD_DRIVE;
            port2status = SECTOR0;
            signalInterrupts = false;
        });
    }

    private void notifyDiskSelected() {
        boolean tmpSelected = inReadLock(() -> selected);
        for (DriveListener listener : listeners) {
            listener.driveSelect(tmpSelected);
        }
    }

    private void notifyParamsChanged() {
        DriveParameters parameters = getDriveParameters();
        for (DriveListener listener : listeners) {
            listener.driveParamsChanged(parameters);
        }
    }

    private void signalInterrupt() {
        if (interruptsSupported && cpu.isInterruptSupported()) {
            cpu.signalInterrupt(rstInterrupt);
        }
    }

    private <T> T inWriteLock(Callable<T> action) {
        positionLock.writeLock().lock();
        try {
            return action.call();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            positionLock.writeLock().unlock();
        }
    }

    private void inWriteLock(Runnable action) {
        positionLock.writeLock().lock();
        try {
            action.run();
        } finally {
            positionLock.writeLock().unlock();
        }
    }

    private <T> T inReadLock(Callable<T> action) {
        positionLock.readLock().lock();
        try {
            return action.call();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            positionLock.readLock().unlock();
        }
    }
}
